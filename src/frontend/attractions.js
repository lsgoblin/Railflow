import { el } from "./ui.js";
import { errorText } from "./api.js";
import { gcj02ToWgs84, wgs84ToGcj02 } from "./map.js?v=20261216-stay";

const cityKey = name => name?.trim().replace(/市$/, "");
const sameCity = (a, b) => cityKey(a) === cityKey(b);
const coordinates = new WeakMap();
function point(item) {
  if (!coordinates.has(item)) coordinates.set(item, gcj02ToWgs84(item.longitude, item.latitude));
  return coordinates.get(item);
}
const line = text => el("div", { class: "stay-note", text });
const action = (text, click, disabled = false) => el("button", {
  text, attrs: { type: "button", disabled }, on: { click },
});
const row = (...children) => el("div", { class: "stay-actions" }, ...children);

function stationCenter(station) {
  if (!station?.stopName || !Number.isFinite(station.longitude) || !Number.isFinite(station.latitude)) return null;
  const [longitude, latitude] = wgs84ToGcj02(station.longitude, station.latitude);
  return { kind: "STATION", name: station.stopName,
    longitude: +longitude.toFixed(6), latitude: +latitude.toFixed(6), poiId: null };
}

function validList(list, stay) {
  return list?.source === "AMAP" && list.coordinateSystem === "GCJ-02" &&
    sameCity(list.city, stay.city) && Array.isArray(list.items) &&
    list.items.every(p => p?.poiId && p.name && (sameCity(p.city, stay.city) || sameCity(p.district, stay.city)) &&
      Number.isFinite(p.longitude) && Number.isFinite(p.latitude));
}

export function createAttractions({ api, getRoute, popup, redraw, fit, goRoute, say, busy, run }) {
  // Trip objects live only in the workspace. Saved snapshots never include these maps.
  const selections = new WeakMap();
  let routeKey, owner, stays = [], active, preview, temporary = [];
  let generation = 0, nextQuery = 0, controller;
  const entries = () => [...stays, ...temporary];
  const identity = stay => ({ targetTrip: stay.trip, itineraryVersion: stay.version, nodeId: stay.id });
  function interrupt() {
    generation++;
    controller?.abort();
    controller = null;
    for (const s of entries()) s.loading = false;
  }

  function sync() {
    const { trip, version, nodes, plan, entry } = getRoute();
    const visits = nodes.slice(1).map(({ id, city }, i) => ({
      id, city: city.name, cityId: city.cityId, trip, version, index: i + 1,
      station: stationCenter(plan?.legs[i]?.trains.at(-1)?.toStation),
    }));
    const key = JSON.stringify([trip, version, visits]);
    if (entry === owner && routeKey === key) return;
    interrupt();
    for (const s of entries()) expire(s);
    routeKey = key;
    owner = entry;
    active = preview = null;
    temporary = [];
    popup.hidden = true;
    popup.replaceChildren();
    const previous = selections.get(owner);
    const retained = new Map();
    const origin = nodes[0];
    const hidden = previous?.get(origin?.id);
    if (hidden && hidden.cityId === origin.city.cityId) retained.set(origin.id, hidden);
    stays = visits.map(visit => {
      const old = previous?.get(visit.id);
      const selected = old?.cityId === visit.cityId ? old.selected : new Map();
      retained.set(visit.id, { cityId: visit.cityId, selected });
      return { ...visit, selected };
    });
    selections.set(owner, retained);
  }

  function expire(s) {
    if (s.chat) s.chat.replaceChildren(line("候选已更新，请查看最新结果。"));
    s.chat = s.list = s.retry = s.feedback = s.tips = null;
  }
  function choose(s) {
    if (s === active) return;
    interrupt();
    for (const other of entries()) if (other !== s) expire(other);
    if (s.id) temporary = [];
    active = s;
    preview = null;
  }
  function current(s, item) {
    sync();
    return entries().includes(s) && (s.selected.get(item.poiId) === item || s.list?.items.includes(item));
  }
  function locate(s, item) {
    if (!current(s, item)) return;
    choose(s);
    generation++;
    if (s.list) s.list.focusId = item.poiId;
    preview = { s, item };
    refresh();
    fit([point(item)]);
  }
  function change(s, item, add) {
    if (!s.id || !current(s, item)) return "未能确认本次停留，请重新选择。";
    const exists = s.selected.has(item.poiId);
    if (add && !exists) s.selected.set(item.poiId, item);
    if (!add) {
      s.selected.delete(item.poiId);
      if (preview?.s === s && preview.item.poiId === item.poiId) preview = null;
    }
    return item.name + (add ? exists ? "已在清单中" : "已加入" : exists ? "已移除" : "不在清单中");
  }
  function edit(s, item, add) {
    if (!current(s, item)) return;
    choose(s);
    interrupt();
    s.retry = null;
    s.feedback = change(s, item, add);
    if (add && s.list?.items.includes(item)) s.list.focusId = item.poiId;
    refresh();
  }
  function title(s) {
    const group = s.id ? stays : temporary;
    return group.filter(other => sameCity(s.city, other.city)).length > 1 ? s.city + "（行程第 " + (s.index + 1) + " 站）" : s.city;
  }
  function detail(s, item, mode, i) {
    const selected = s.selected.has(item.poiId);
    const center = s.list?.center;
    const distance = center && Number.isFinite(item.distanceMeters) && s.list.items.includes(item)
      ? "距" + center.name + "直线 " + item.distanceMeters + " 米" : "";
    const address = [...new Set([item.city, item.district, item.address].filter(Boolean))].join(" ");
    const tip = s.tips?.[i];
    const list = s.list;
    return el("div", { class: "stay-item", dataset: { poi: item.poiId, selected } },
      el("strong", { text: (mode === "candidate" ? (i + 1) + ". " : "") + item.name }),
      line(address), distance && line(distance), item.category && line(item.category), tip && line(tip),
      row(mode !== "map" && action("地图查看", () => locate(s, item)),
        s.id && (selected ? action("移除", () => edit(s, item, false))
          : action("加入" + s.city + "停留", () => edit(s, item, true))),
        selected && mode !== "saved" && action("查看路线", () => goRoute(s.id)),
        mode === "candidate" && action("探索附近", () => list === s.list && follow(s, "NEARBY", i))));
  }
  function candidates(s) {
    if (!s.list) return [];
    const { center, items } = s.list;
    return [line("高德地图 · " + (center ? center.name + "附近" : s.city + "全城")),
      ...items.map((item, i) => detail(s, item, "candidate", i)),
      action("换一批", () => follow(s, "NEXT"))];
  }
  function feedback(s) {
    return el("div", { class: "stay-note", attrs: { role: "status" } },
      s.loading ? "正在查找景点…" : s.feedback, s.retry && action("重试", s.retry));
  }
  function paint() {
    for (const s of entries()) {
      for (const slot of document.querySelectorAll('[data-stay="' + s.id + '"]')) {
        slot.replaceChildren(row(el("strong", { text: title(s) + " · 已选 " + s.selected.size }),
          action("找景点", () => search(s), s.loading)), feedback(s),
          ...[...s.selected.values()].filter(item => !s.list?.items.some(p => p.poiId === item.poiId))
            .map(item => detail(s, item, "saved")),
          ...candidates(s));
      }
      if (s.chat) s.chat.replaceChildren(feedback(s), ...candidates(s));
    }
    popup.hidden = !preview;
    popup.replaceChildren();
    if (preview) {
      const { s, item } = preview;
      popup.append(row(el("strong", { text: title(s) }), action("关闭", () => { preview = null; refresh(); })),
        detail(s, item, "map", s.list?.items.indexOf(item)), feedback(s));
    }
  }
  function refresh() {
    sync();
    paint();
    redraw();
  }
  function pins() {
    sync();
    const result = [];
    for (const s of entries()) {
      const items = new Map(s.selected);
      for (const p of s.list?.items ?? []) items.set(p.poiId, p);
      for (const item of items.values()) {
        const selected = s.selected.has(item.poiId);
        result.push({ coord: point(item), selected, number: s.list?.items.indexOf(item) + 1,
          label: title(s) + " " + item.name + (selected ? " 已选" : " 候选"),
          preview: preview?.s === s && preview.item.poiId === item.poiId,
          open: () => locate(s, item) });
      }
    }
    return result.sort((a, b) => Number(a.preview) - Number(b.preview));
  }
  async function waitSlot(signal) {
    const delay = nextQuery - performance.now();
    if (delay > 0) await new Promise(resolve => setTimeout(resolve, delay));
    if (!signal.aborted) nextQuery = performance.now() + 1000;
  }
  async function search(s) {
    sync();
    if (!stays.includes(s)) return;
    choose(s);
    interrupt();
    const request = controller = new AbortController();
    s.loading = true;
    s.retry = null;
    refresh();
    const center = s.station;
    const params = { city: s.city };
    if (center) Object.assign(params, { centerKind: center.kind, centerName: center.name,
      longitude: center.longitude, latitude: center.latitude });
    await waitSlot(request.signal);
    if (request.signal.aborted) return;
    const { ok, data, error } = await api.attractions(params, request.signal);
    sync();
    if (request.signal.aborted || controller !== request) return;
    controller = null;
    s.loading = false;
    generation++;
    if (!ok || !validList(data, s) || !data.items.length) {
      s.feedback = !ok ? errorText(error) : data?.items?.length ? "地点信息不完整。" : "没有匹配的景点，请调整条件。";
      s.retry = () => search(s);
    } else {
      expire(s);
      preview = null;
      s.list = { ...data, ...identity(s), keyword: null, exclude: [], page: 1, seen: data.items.map(p => p.poiId) };
      s.feedback = center ? "" : "尚无实际到达站，已按城市查找。";
    }
    refresh();
    if (s.list) fit(s.list.items.map(point));
  }

  function follow(s, command, i) {
    if (!entries().includes(s) || !s.list) return;
    const nearby = command === "NEARBY";
    const message = nearby ? "探索" + s.list.items[i].name + "附近的景点" : "换一批";
    direct(s, { action: command, city: s.city, all: false, keyword: null, exclude: [],
      indices: nearby ? [i + 1] : [], names: [], station: false }, message);
  }

  function direct(s, command, message) {
    sync();
    if (!entries().includes(s) || busy()) return;
    choose(s);
    run(message, { command, s, generation });
  }

  function summary() {
    const route = routeKey;
    const selected = stays.flatMap(s => [...s.selected.values()]);
    const lines = stays.map(s => title(s) + "（" + s.selected.size + "）" +
      [...s.selected.values()].map(p => p.name).join("、"));
    say(["共选 " + selected.length + " 处景点", ...lines].join("\n"), selected.length > 0 &&
      action("查看全部已选", () => {
        sync();
        if (route !== routeKey) return say("行程已更新，请重新查看清单。");
        const points = stays.flatMap(s => [...s.selected.values()].map(point));
        if (points.length) fit(points);
      }));
  }
  function accept(s, body, result) {
    const matches = value => value && Object.entries(identity(s)).every(([k, v]) => value[k] === v);
    const { action: kind, list, poiIds = [], tips, reply } = result ?? {};
    const requested = body.attraction.action;
    if (!matches(result) || result.requestId !== body.requestId ||
      !Array.isArray(poiIds) || (kind !== requested && kind !== "ASK") ||
      (list && (!matches(list) || !validList(list, s)))) return false;
    if (kind === "ADD" || kind === "REMOVE") {
      if (list || !s.id || !poiIds.length) return false;
      const add = kind === "ADD";
      const pool = add ? s.list?.items ?? [] : [...s.selected.values()];
      const items = poiIds.map(id => pool.find(p => p.poiId === id));
      if (items.some(p => !p)) return false;
      s.feedback = items.map(item => change(s, item, add)).join("，");
      if (add && items.length === 1) s.list.focusId = items[0].poiId;
      say(title(s) + " · " + s.feedback + (reply ? "。" + reply : ""));
    } else if (list?.items.length) {
      expire(s);
      preview = null;
      s.list = list;
      s.tips = tips;
      s.chat = el("div", { class: "stay-chat" });
      say(title(s) + " · " + (reply || "推荐景点") + (s.id ? "" : "（暂时仅可浏览）"), s.chat);
    } else {
      if (list && kind !== "NEXT") {
        expire(s);
        preview = null;
      }
      const stamp = generation;
      say(reply || "没有找到匹配的景点，请调整条件。", list && action("重试", () => {
        if (stamp === generation) direct(s, { ...body.attraction, all: false }, body.message);
        else say("停留或候选已变化，请重新查询。");
      }));
      if (kind === "DETAIL" && poiIds.length === 1) {
        const item = s.list?.items.find(p => p.poiId === poiIds[0]);
        if (item) locate(s, item);
      }
    }
    return true;
  }

  async function handle(turn, command, message, { trip, draft, forced, before, browsingDraft }) {
    sync();
    if (forced && (!entries().includes(forced.s) || forced.generation !== generation) ||
      !draft && before !== generation) return say("景点列表已变化，请按当前清单重新选择。");
    if (command.action === "SUMMARY") {
      if (trip !== getRoute().trip) return say("请先查看目标行程的路线。");
      return summary();
    }
    const city = command.city;
    const visible = trip === getRoute().trip;
    if (browsingDraft) {
      interrupt();
      for (const s of entries()) expire(s);
      active = preview = null;
      temporary = [...(draft.stops ?? []), draft.destination].filter(Boolean).map((node, index) => ({
        trip, version: getRoute().version, id: null, city: node.city.name, index: index + 1,
        selected: new Map(), station: null,
      }));
      refresh();
    }
    const pending = temporary.filter(s => s.trip === trip);
    const available = pending.length ? pending : visible && !browsingDraft ? stays : [];
    const targets = forced ? [forced.s] : command.all ? available
      : city ? available.filter(s => sameCity(s.city, city))
      : !browsingDraft && active?.trip === trip ? [active] : available;
    if (!targets.length) return say(city ? "请先确认将" + city + "设为行程停留，再探索景点。" : "请先确认要探索的停留城市。");
    if (!command.all && targets.length > 1) {
      const stamp = generation;
      return say("请选择这次要操作的停留。", row(...targets.map(s => action(title(s), () => {
        if (generation === stamp) direct(s, command, message);
        else say("停留已变化，请重新选择。");
      }))));
    }
    interrupt();
    if (command.all) {
      for (const s of entries()) expire(s);
      active = preview = null;
    } else choose(targets[0]);
    refresh();
    const stamp = generation;
    for (const s of targets) {
      if (!turn.budget.remainingCalls) {
        say("已达到本轮查询上限，请单独查询剩余停留。");
        break;
      }
      const query = ["SEARCH", "NEARBY", "NEXT", "DETAIL"].includes(command.action);
      if (query) await waitSlot(turn.signal);
      turn.assertActive();
      sync();
      if (stamp !== generation) break;
      const body = { ...identity(s), requestId: crypto.randomUUID(), message, city: s.city, attraction: command,
        station: s.station ?? null, current: s.list ?? null, selected: [...s.selected.values()] };
      const response = await turn.call("attraction", signal => api.attractionTurn(body, signal));
      sync();
      if (stamp !== generation) {
        say("停留或候选已变化，请重新选择。");
        break;
      }
      if (!response.ok || !accept(s, body, response.data)) {
        const retry = action("重试", () => {
          if (stamp === generation) direct(s, { ...command, all: false }, message);
          else say("停留或候选已变化，请重新查询。");
        });
        say(title(s) + " · " + (response.ok ? "无法确认这次景点结果。" : errorText(response.error)), retry);
      }
      refresh();
    }
    const points = targets.flatMap(s => s.list?.items.map(point) ?? []);
    if (stamp === generation && points.length && ["SEARCH", "NEARBY", "NEXT"].includes(command.action)) fit(points);
  }
  return {
    pins, handle,
    render() { sync(); paint(); },
    slot: id => el("div", { class: "stay-slot", dataset: { stay: id } }),
    get generation() { sync(); return generation; },
    context(trip) {
      sync();
      if (active?.trip === trip) return { city: active.city, names: active.list?.items.map(item => item.name) ?? [] };
    },
  };
}
