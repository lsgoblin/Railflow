import { el } from "./ui.js";
import { errorText } from "./api.js";
import { gcj02ToWgs84, wgs84ToGcj02 } from "./map.js?v=20261216-stay";

const cityKey = name => typeof name === "string" ? name.trim().replace(/市$/, "") : null;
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

function validPlace(item) {
  return typeof item?.poiId === "string" && item.poiId.trim() && item.poiId.length <= 64 &&
    typeof item.name === "string" && item.name.trim() &&
    Number.isFinite(item.longitude) && Math.abs(item.longitude) <= 180 &&
    Number.isFinite(item.latitude) && Math.abs(item.latitude) <= 90;
}

function validList(list, stay) {
  return list?.source === "AMAP" && list.coordinateSystem === "GCJ-02" &&
    sameCity(list.city, stay.city) && Array.isArray(list.items) &&
    list.items.every(p => validPlace(p) && (sameCity(p.city, stay.city) || sameCity(p.district, stay.city))) &&
    new Set(list.items.map(p => p.poiId)).size === list.items.length;
}

export function createAttractions({ api, getRoute, popup, redraw, fit, goRoute, say, busy, run, favoriteButton }) {
  // Trip objects live only in the workspace. Saved snapshots never include these maps.
  const stayStates = new WeakMap();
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
    const previous = stayStates.get(owner);
    const retained = new Map();
    const origin = nodes[0];
    const hidden = previous?.get(origin?.id);
    if (hidden && hidden.cityId === origin.city.cityId) retained.set(origin.id, hidden);
    stays = visits.map(visit => {
      const old = previous?.get(visit.id);
      const state = old?.cityId === visit.cityId ? old : {
        cityId: visit.cityId, selected: new Map(), view: { expanded: false, scroll: 0 },
      };
      retained.set(visit.id, state);
      return { ...visit, ...state };
    });
    stayStates.set(owner, retained);
  }

  function expire(s) {
    if (s.chat) s.chat.replaceChildren(line("候选已更新，请查看最新结果。"));
    s.chat = s.list = s.retry = s.feedback = s.tips = s.notice = null;
    s.basic = false;
  }
  function choose(s) {
    if (s === active) return;
    interrupt();
    // Keep each stay's list for its own controls. A different stay cannot inherit its numbered references.
    if (s.id) {
      for (const other of temporary) expire(other);
      temporary = [];
    }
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
    interrupt();
    if (s.list) s.list.focusId = item.poiId;
    preview = { s, item };
    refresh();
    fit([point(item)]);
  }
  function change(s, item, add) {
    if (!s.id || !current(s, item)) return "未能确认本次停留，请重新选择。";
    return updateSelection(s, item, add);
  }
  function updateSelection(s, item, add) {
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
  function detail(s, item, mode, i, route) {
    const selected = s.selected.has(item.poiId);
    const center = s.list?.center;
    const distance = center && Number.isFinite(item.distanceMeters) && s.list.items.includes(item)
      ? "距" + center.name + "直线 " + item.distanceMeters + " 米" : "";
    const address = [...new Set([item.city, item.district, item.address].filter(Boolean))].join(" ");
    const tip = s.tips?.[i];
    const list = s.list;
    return el("div", { class: "stay-item", dataset: { poi: item.poiId, selected } },
      el("strong", { text: (mode === "candidate" ? (i + 1) + ". " : "") + item.name }),
      item.category && line(item.category), address && line(address), distance && line(distance),
      tip && el("p", { class: "stay-reason", text: tip }),
      row(mode !== "map" && action("地图查看", () => locate(s, item)),
        s.id && (selected ? action("移除", () => edit(s, item, false))
          : action("加入" + s.city + "停留", () => edit(s, item, true))),
        selected && mode !== "saved" && action("查看路线", () => goRoute(s.id)),
        mode === "candidate" && action("探索附近", () => list === s.list && follow(s, route, "NEARBY", i), s.loading),
        favoriteButton?.(item, s.cityId)));
  }
  function candidates(s, route) {
    if (!s.list) return [];
    const list = s.list;
    const { center, items, preferences: prefs, hasMore } = list;
    const tags = [...(prefs?.interests ?? []), ...(prefs?.exclude ?? list.exclude ?? []).map(term => "排除 " + term)];
    if (prefs?.timeLimitMinutes) tags.push("限时 " + prefs.timeLimitMinutes + " 分钟");
    if (prefs?.returnStation) tags.push("返回 " + prefs.returnStation);
    const mode = s.basic ? "普通搜索" : center ? "附近推荐" :
      list.mode === "PERSONALIZED" ? "个性化推荐" : "热门推荐";
    return [
      row(el("strong", { text: title(s) + " · " + mode }),
        hasMore !== false && action("换一批", () => list === s.list && follow(s, route, "NEXT"), s.loading)),
      line("高德地图 · " + (center ? center.name + "附近 · 直线距离" : s.city + "全城")),
      tags.length > 0 && el("div", { class: "stay-tags" }, tags.map(text => el("span", { text: s.basic ? "未应用：" + text : text }))),
      s.notice && line(s.notice),
      ...items.map((item, i) => detail(s, item, "candidate", i, route)),
      hasMore === false && !s.notice?.includes("没有更多匹配") && line("没有更多匹配，请调整条件。"),
      (center || !items.length) && action(center ? "查看全城" : "重新查找",
        () => list === s.list && follow(s, route, "SEARCH"), s.loading),
    ].filter(Boolean);
  }
  function feedback(s) {
    return el("div", { class: "stay-note", attrs: { role: "status" } },
      s.loading ? "正在查找景点…" : s.feedback, s.retry && action("重试", s.retry));
  }
  function showBody(s, toggle, body) {
    const { expanded, scroll } = s.view;
    toggle.setAttribute("aria-expanded", String(expanded));
    toggle.setAttribute("aria-label", (expanded ? "收起" : "展开") + title(s) + "找景点");
    body.hidden = !expanded;
    if (expanded) body.scrollTop = scroll;
  }
  function paintSlot(slot, s) {
    const view = s.view;
    let toggle = slot.querySelector(".stay-toggle");
    let body = slot.querySelector(".stay-body");
    if (!toggle || slot.stay !== s) {
      slot.stay = s;
      const id = "stay-" + crypto.randomUUID();
      body = el("div", { class: "stay-body", attrs: { id } });
      body.addEventListener("scroll", () => {
        if (!body.hidden && body.isConnected) view.scroll = body.scrollTop;
      });
      toggle = action("找景点", () => {
        if (!entries().includes(s)) return;
        if (view.expanded) {
          view.scroll = body.scrollTop;
          toggle.focus({ preventScroll: true });
        }
        view.expanded = !view.expanded;
        const firstOpen = view.expanded && !view.opened;
        if (view.expanded) view.opened = true;
        if (firstOpen && !s.list && !s.loading && !s.retry) search(s);
        else showBody(s, toggle, body);
      });
      toggle.className = "stay-toggle";
      toggle.setAttribute("aria-controls", id);
      slot.replaceChildren(row(el("strong"), toggle), body);
    }
    slot.querySelector("strong").replaceChildren(title(s),
      el("span", { class: s.selected.size ? "" : "visually-hidden", text: " · 已选 " + s.selected.size }));
    const focused = body.contains(document.activeElement) ? document.activeElement : null;
    const card = focused?.closest(".stay-item");
    const index = card ? [...card.querySelectorAll("button")].indexOf(focused) : -1;
    body.replaceChildren(feedback(s),
      ...(!s.loading && !s.list && !s.retry ? [action("重新查找", () => search(s))] : []),
      ...[...s.selected.values()].filter(item => !s.list?.items.some(p => p.poiId === item.poiId))
        .map(item => detail(s, item, "saved")),
      ...candidates(s, true));
    showBody(s, toggle, body);
    if (focused && !body.hidden) {
      const target = card
        ? [...body.querySelectorAll(".stay-item")].find(item => item.dataset.poi === card.dataset.poi)
            ?.querySelectorAll("button")[index]
        : [...body.querySelectorAll("button")].find(button => button.textContent === focused.textContent);
      (target && !target.disabled ? target : toggle).focus({ preventScroll: true });
    }
  }
  function paint() {
    for (const s of entries()) {
      for (const slot of document.querySelectorAll('[data-stay="' + s.id + '"]')) {
        paintSlot(slot, s);
      }
      if (s.chat) s.chat.replaceChildren(feedback(s), ...candidates(s, false));
    }
    popup.hidden = !preview;
    popup.replaceChildren();
    if (preview?.favorite) {
      const { item, cityId } = preview;
      popup.append(row(el("strong", { text: item.name }), action("关闭", closeFavoritePreview)),
        line([item.city, item.district, item.address].filter(Boolean).join(" ")), favoriteButton?.(item, cityId) ?? "");
    } else if (preview) {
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
    if (preview?.favorite) {
      const { item } = preview;
      result.push({ coord: point(item), label: "收藏预览 " + item.name, selected: false, preview: true,
        number: "☆", open: () => fit([point(item)]) });
    }
    return result.sort((a, b) => Number(a.preview) - Number(b.preview));
  }
  function closeFavoritePreview() {
    if (!preview?.favorite) return;
    preview = null;
    refresh();
  }
  function previewFavorite(item, cityId) {
    if (!validPlace(item)) return false;
    sync();
    preview = { favorite: true, item, cityId };
    refresh();
    fit([point(item)]);
    return true;
  }
  function addToStay(nodeId, item, cityId) {
    sync();
    const s = stays.find(stay => stay.id === nodeId && stay.cityId === cityId);
    if (!s || !cityId || !validPlace(item) || !(sameCity(s.city, item.city) || sameCity(s.city, item.district))) {
      return "未能确认本次停留，请重新选择。";
    }
    choose(s);
    interrupt();
    s.retry = null;
    s.feedback = updateSelection(s, item, true);
    refresh();
    return s.feedback;
  }
  async function waitSlot(signal) {
    const delay = nextQuery - performance.now();
    if (delay > 0) await new Promise(resolve => setTimeout(resolve, delay));
    if (!signal.aborted) nextQuery = performance.now() + 1000;
  }
  function requestBody(s, command, message) {
    return { ...identity(s), requestId: crypto.randomUUID(), message, city: s.city, attraction: command,
      station: s.station ?? null, current: s.list ?? null, selected: [...s.selected.values()] };
  }

  // Only the route UI can fall back when the AI endpoint is restricted to localhost.
  async function basicSearch(s, body, signal) {
    const { current, attraction } = body;
    const next = attraction.action === "NEXT";
    const focus = current?.items[attraction.indices[0] - 1];
    const center = next ? current.center : focus && {
      kind: "POI", name: focus.name, poiId: focus.poiId, longitude: focus.longitude, latitude: focus.latitude,
    };
    const prefs = current?.preferences;
    if (prefs?.exclude?.length || current?.exclude?.length) {
      return { ok: false, error: { message: "普通搜索无法保证排除条件，已保留原列表。" } };
    }
    const page = next && s.basic ? current.page + 1 : 1;
    const params = { city: s.city, page };
    if (center) {
      Object.assign(params, { centerKind: center.kind, centerName: center.name,
        longitude: center.longitude, latitude: center.latitude });
      if (center.poiId) params.poiId = center.poiId;
    }
    const response = await api.attractions(params, signal);
    if (!response.ok) return response;
    const data = response.data;
    if (!validList(data, s) || (data.center?.poiId ?? null) !== (center?.poiId ?? null) ||
        Boolean(data.center) !== Boolean(center)) return { ok: false, error: { message: "无法确认普通搜索结果。" } };
    const seen = new Set(next ? [...(current.seen ?? []), ...current.items.map(p => p.poiId)] : []);
    const items = data.items.filter(item => !seen.has(item.poiId));
    items.forEach(item => seen.add(item.poiId));
    const list = { ...data, ...identity(s), city: s.city, items, page, seen: [...seen], keyword: null, exclude: [],
      preferences: prefs, mode: center ? "NEARBY" : "POPULAR", degraded: true, hasMore: data.items.length ? null : false };
    return { ok: true, data: { ...identity(s), requestId: body.requestId, action: attraction.action, list,
      tips: items.map(() => ""), reply: "AI 仅限本机，已使用高德普通搜索，未应用个性化偏好。" } };
  }

  async function search(s, command = "SEARCH", i) {
    sync();
    if (!stays.includes(s) || s.loading) return;
    choose(s);
    interrupt();
    const request = controller = new AbortController();
    s.loading = true;
    s.retry = s.feedback = null;
    const nearby = command === "NEARBY";
    const message = nearby ? "探索" + s.list.items[i].name + "附近的景点" : command === "NEXT" ? "换一批" : "推荐" + s.city + "全城景点";
    const body = requestBody(s, { action: command, city: s.city, all: false, keyword: null, exclude: [],
      indices: nearby ? [i + 1] : [], names: [], station: false }, message);
    refresh();
    const current = () => {
      sync();
      return !request.signal.aborted && controller === request;
    };
    await waitSlot(request.signal);
    if (!current()) return;
    let response = await api.attractionTurn(body, request.signal);
    if (!current()) return;
    const basic = !response.ok && response.httpStatus === 403 && response.error.code === "AI_LOCAL_ONLY";
    if (basic) {
      response = await basicSearch(s, body, request.signal);
      if (!current()) return;
    }
    controller = null;
    s.loading = false;
    generation++;
    if (!response.ok || !accept(s, body, response.data, true, basic)) {
      s.feedback = response.ok ? "无法确认这次景点结果。" : errorText(response.error);
      s.retry = () => search(s, command, i);
    }
    refresh();
    if (response.data?.list === s.list && s.list?.items.length && s.view.expanded) fit(s.list.items.map(point));
  }

  function follow(s, route, command, i) {
    if (!entries().includes(s) || !s.list || s.loading) return;
    if (route) return search(s, command, i);
    const nearby = command === "NEARBY";
    const message = nearby ? "探索" + s.list.items[i].name + "附近的景点" : command === "NEXT" ? "换一批" : "查看全城";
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
  function accept(s, body, result, route = false, basic = false) {
    const matches = value => value && Object.entries(identity(s)).every(([k, v]) => value[k] === v);
    const { action: kind, list, poiIds = [], tips, reply } = result ?? {};
    const requested = body.attraction.action;
    if (!matches(result) || result.requestId !== body.requestId ||
      (!list && ["SEARCH", "NEARBY", "NEXT"].includes(kind)) ||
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
    } else if (list) {
      if (!["SEARCH", "NEARBY", "NEXT", "DETAIL"].includes(kind) ||
          (list.mode && !["POPULAR", "PERSONALIZED", "NEARBY"].includes(list.mode)) ||
          (list.preferences && ![list.preferences.interests ?? [], list.preferences.exclude ?? []]
            .every(values => Array.isArray(values) && values.every(value => typeof value === "string"))) ||
          (list.exclude != null && !Array.isArray(list.exclude)) ||
          !Array.isArray(tips) || tips.length !== list.items.length || tips.some(t => typeof t !== "string") ||
          (list.mode && (list.mode === "NEARBY") !== Boolean(list.center))) return false;
      if (!route) expire(s);
      s.retry = s.feedback = null;
      preview = null;
      if (s.view) s.view.scroll = 0;
      s.list = list;
      s.tips = tips;
      s.basic = basic;
      s.notice = reply || (list.degraded ? "部分结果未能核验。" : !list.items.length ? "本批暂无匹配，请调整条件。" : "");
      if (!route) {
        s.chat = el("div", { class: "stay-chat" });
        say(title(s) + " · " + (s.id ? "推荐景点" : "推荐景点（暂时仅可浏览）"), s.chat);
      }
    } else {
      if (route) s.feedback = reply || "请确认查询条件。";
      else say(reply || "没有找到匹配的景点，请调整条件。");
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
    const relative = command.indices?.length || command.action === "NEXT" ||
      (command.action === "NEARBY" || command.action === "DETAIL") && !command.station && !command.names?.length;
    if (!forced && relative && targets[0] !== active) {
      return say("请先在目标停留查看当前景点，再按名称或序号选择。");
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
      const body = requestBody(s, command, message);
      let response;
      if (query) {
        s.loading = true;
        s.retry = null;
        paint();
      }
      try {
        response = await turn.call("attraction", signal => api.attractionTurn(body, signal));
      } finally {
        if (query && stamp === generation) {
          s.loading = false;
          paint();
        }
      }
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
        s.feedback = response.ok ? "无法确认这次景点结果。" : errorText(response.error);
        say(title(s) + " · " + s.feedback, retry);
      }
      refresh();
    }
    const points = targets.flatMap(s => s.list?.items.map(point) ?? []);
    if (stamp === generation && points.length && ["SEARCH", "NEARBY", "NEXT"].includes(command.action)) fit(points);
  }
  return {
    pins, handle, addToStay, previewFavorite, closeFavoritePreview,
    render() { sync(); paint(); },
    slot: id => el("div", { class: "stay-slot", dataset: { stay: id } }),
    get generation() { sync(); return generation; },
    context(trip) {
      sync();
      if (active?.trip === trip) return { city: active.city, names: active.list?.items.map(item => item.name) ?? [] };
    },
  };
}
