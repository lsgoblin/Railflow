/* 统一城市行程。所有选站、时刻和区间结果均以历史回放 API 为准。 */
import config from "./config.js";
import { createApi, errorText } from "./api.js";
import { gcj02ToWgs84, initMapController } from "./map.js";
import { closeModal, el, ICONS, openModal } from "./ui.js";
import { mergeIntent, mergeManualStops, questions } from "./ai-itinerary.js";
import { AiTurnError, createAiTurn, requireAiResponse } from "./ai-turn.js";
import { createAiPlanApplication, matchesRailDispatch } from "./ai-plan-receipt.js";
import { requestAiRailTurn } from "./ai-rail-turn.js";
import { formatAiRailResult } from "./ai-rail-result.js";
import { clearDrafts, clearInvalidDrafts, draftStorageStatus, getDraft, invalidDraftCount, listDrafts,
  removeDraft, saveDraft } from "./drafts.js";

const $ = (selector) => document.querySelector(selector);
const api = createApi({ live: true });
const panel = $("#workspace-panel");
const itinerary = $("#itinerary");
const results = $("#replay-results");
const status = $("#query-status");
const search = $("#location-search");
const suggestions = $("#location-results");
const placeSearch = $("#place-search");
const placeStatus = $("#place-status");
const placeResults = $("#place-results");
const placeDetails = $("#place-details");
const departure = $("#departure-date");
const reference = $("#reference-date");
const transfer = $("#transfer-minutes");
const toggle = $("#panel-toggle");
const aiInput = $("#ai-input");
const aiSend = $("#ai-send");
const aiCancel = $("#ai-cancel");
const aiStatus = $("#ai-status");
const aiRecovery = $("#ai-recovery");
const aiLog = $("#ai-log");
const draftsList = $("#drafts-list");
const draftsStatus = $("#drafts-status");
const saveDraftButton = $("#save-draft");
const draftSaveStatus = $("#draft-save-status");
const nodes = [];
const stationLists = new Map();
const stations = new Map();
const cities = new Map();
let catalogStations = [];
let context;
let map;
let nextNodeId = 1;
let plan;
let geometry = new Map();
let planRequest;
let searchRequest;
let placeRequest;
let selectedPlace;
let searchTimer;
let composingSearch = false;
let selectedTrain;
let aiTurn;
let aiDraft;
let aiQueryDraft;
let aiPreview;
const trips = new Map([[1, {}]]);
let visibleTrip = 1;
let targetTrip = 1;
let sessionTransfer;
let sessionPreference;
let appliedSuggestion;
let routeVersion = 0;
let departureEdited = false;
let lastUnanswered;

const coordinate = ({ longitude, latitude }) => [longitude, latitude];
const cityLabel = ({ name, administration }) => name === administration ? name : `${name} · ${administration}`;
const stationLabel = (city, station) => `${station.stopName}（${station.stopId}） · ${cityLabel(city)}`;
const hotspotStationRadiusMeters = 1500;
const stripStationSuffix = (name) => name.replace(/(?:火车)?站$/, "");
const button = (text, action, attrs = {}) =>
  el("button", { class: "button button-secondary", text, attrs: { type: "button", ...attrs }, on: { click: action } });
const clock = (dateTime) => dateTime.slice(0, 16).replace("T", " ");
const trainKey = (leg, index) => `${leg.index}-${index}`;
const minutes = (seconds) => Number((seconds / 60).toFixed(2));
const geometryReasons = {
  NO_SHAPE: "源数据缺少轨迹",
  INVALID_SHAPE: "源轨迹无效",
  INVALID_STATION_COORDINATE: "站点坐标无效",
  BOUNDARY_UNRESOLVED: "无法匹配铁路区间边界",
  BOUNDARY_AMBIGUOUS: "铁路区间边界有多个匹配",
};

function setCollapsed(collapsed) {
  panel.dataset.compact = String(collapsed);
  $("#panel-body").hidden = collapsed;
  toggle.setAttribute("aria-expanded", String(!collapsed));
  toggle.textContent = collapsed ? `展开行程（${nodes.length} 城）` : "收起行程";
}

function focusCard(card, control) {
  const target = control && card?.querySelector(`[data-control="${control}"]:not(:disabled)`);
  (target || card)?.focus();
}

function focusNode(nodeId, control) {
  showTab("route");
  focusCard(document.getElementById(`visit-${nodeId}`), control);
}

function editNodes(previous, focusId, control) {
  const current = currentAiDraft();
  const patch = aiDraft && targetTrip === visibleTrip ? mergeManualStops(aiDraft, previous, nodes) : {};
  if (previous[0] !== nodes[0]) patch.origin = current.origin;
  if ((previous.length > 1 ? previous.at(-1) : null) !== current.destination) {
    patch.destination = current.destination;
    patch.suggestion = current.suggestion;
  }
  invalidateAi(patch);
  renderNodes();
  recalculate();
  if (focusId) focusNode(focusId, control);
}

function addCity(city, station) {
  const previous = [...nodes];
  const node = { id: nextNodeId++, city, arrivalStopId: station?.stopId, departureStopId: station?.stopId };
  nodes.push(node);
  if (station) stations.set(station.stopId, station);
  editNodes(previous);
  if (!stationLists.has(city.cityId)) loadStations(city.cityId);
}

function mapFocusTarget() {
  if (panel.dataset.compact === "true") return toggle;
  if ($("#route-panel").hidden) return $("#drafts-panel").hidden ? $("#ai-tab") : $("#drafts-tab");
  return search;
}

function addMapLocation(city, station, keyboard) {
  const existing = nodes.find((node, index) => node.city.cityId === city.cityId && (!station ||
    (index > 0 && node.arrivalStopId === station.stopId) ||
    ((index === 0 || index < nodes.length - 1) && node.departureStopId === station.stopId)));
  if (existing) {
    focusNode(existing.id);
    return;
  }
  addCity(city, station);
  if (keyboard) mapFocusTarget().focus();
}

function chooseMapStation(matches, keyboard) {
  if (matches.length === 1) {
    const { cityId, station } = matches[0];
    addMapLocation(cities.get(cityId), station, keyboard);
    return;
  }
  const choices = matches.map(({ cityId, station }) => {
    const city = cities.get(cityId);
    return el("li", {}, button(stationLabel(city, station), () => {
      closeModal({ restoreFocus: false });
      addMapLocation(city, station, true);
    }));
  });
  openModal({ title: "选择铁路站", previousFocus: mapFocusTarget(), initialFocus: choices[0].firstElementChild,
    body: el("ul", { class: "replay-matches" }, choices) });
}

function pickHotspot(name, distanceTo) {
  if (!name.endsWith("站")) {
    const cityName = name.replace(/市$/, "");
    const matches = [...cities.values()].filter((city) => city.name.replace(/市$/, "") === cityName);
    if (matches.length === 1) addMapLocation(matches[0]);
    return;
  }

  const stationName = stripStationSuffix(name);
  const matches = catalogStations.filter(({ station }) => stripStationSuffix(station.stopName) === stationName &&
    distanceTo(...coordinate(station)) <= hotspotStationRadiusMeters);
  if (matches.length) chooseMapStation(matches);
}

async function loadStations(cityId) {
  stationLists.set(cityId, { loading: true });
  renderNodes();
  const response = await api.replayCity(context.dataset.version, cityId);
  const items = response.data?.item.stations.map(({ station }) => station);
  stationLists.set(cityId, { items, error: response.error });
  for (const station of items ?? []) stations.set(station.stopId, station);
  renderNodes();
  renderMap();
}

function stationSelect(node, field, title, options) {
  const select = el("select", {
    class: "date-input",
    attrs: { "aria-label": `${node.city.name}${title}`, disabled: !options, "data-control": field },
    on: { change: ({ target }) => {
      node[field] = target.value || undefined;
      editAiNode(node, field);
      recalculate();
    } },
  }, el("option", { text: "自动选站", attrs: { value: "" } }));
  const known = stations.get(node[field]);
  for (const station of options ?? (known ? [known] : [])) {
    select.append(el("option", { text: `${station.stopName}（${station.stopId}）`, attrs: { value: station.stopId } }));
  }
  select.value = node[field] ?? "";
  return el("label", { class: "field" }, el("span", { class: "field-label", text: title }), select);
}

function renderNodes() {
  const focus = document.activeElement?.closest(".replay-node");
  const control = document.activeElement?.dataset.control;
  itinerary.replaceChildren(...nodes.map((node, index) => {
    const first = index === 0;
    const last = index === nodes.length - 1;
    const role = first ? "起点" : last ? "终点" : "停留";
    const entry = stationLists.get(node.city.cityId);
    const move = (offset, action) => {
      const previous = [...nodes];
      const neighbor = nodes[index + offset];
      nodes[index + offset] = node;
      nodes[index] = neighbor;
      editNodes(previous, node.id, action);
    };
    const actionButton = (icon, title, action, disabled) => el("button", {
      class: "icon-button", html: ICONS[icon],
      attrs: { type: "button", "aria-label": `${title}${node.city.name}`, title, disabled, "data-control": icon },
      on: { click: action },
    });
    const card = el("li", { class: "replay-node", attrs: { id: `visit-${node.id}`, tabindex: "-1" } },
      el("div", { class: "replay-node-head" },
        el("div", {}, el("strong", { text: node.city.name }), el("span", { class: "replay-role", text: role })),
        el("div", { class: "replay-node-actions" },
          actionButton("arrowUp", "上移", () => move(-1, "arrowUp"), first),
          actionButton("arrowDown", "下移", () => move(1, "arrowDown"), last),
          actionButton("trash", "移除", () => {
            const previous = [...nodes];
            nodes.splice(index, 1);
            editNodes(previous, (nodes[index] ?? nodes.at(-1))?.id, "trash");
            if (!nodes.length) {
              clearVisibleDraftIdentity();
              search.focus();
            }
          }))),
      el("div", { class: "replay-node-stations" },
        !first && stationSelect(node, "arrivalStopId", "到站", entry?.items),
        (!last || first) && stationSelect(node, "departureStopId", "发站", entry?.items)));
    if (!first && !last) {
      const stay = el("input", {
        class: "date-input", attrs: { type: "number", min: 1, max: 2147483647, step: 1, required: true,
          value: node.stayDays ?? 1, "aria-label": `${node.city.name}停留天数`, "data-control": "stay" },
        on: { input: ({ target }) => {
          node.stayDays = target.valueAsNumber;
          editAiNode(node, "stayDays");
        }, change: () => recalculate() },
      });
      card.querySelector(".replay-node-stations").append(
        el("label", { class: "field" }, el("span", { class: "field-label", text: "停留天数" }), stay));
      if (Number.isNaN(node.stayDays)) stay.value = "";
    }
    if (entry?.error) card.append(button("重试加载车站", () => loadStations(node.city.cityId)));
    return card;
  }));
  if (focus?.id) {
    focusCard(document.getElementById(focus.id), control);
  }
  if (panel.dataset.compact === "true") setCollapsed(true);
}

function clearSearchResults() {
  clearTimeout(searchTimer);
  searchRequest?.abort();
  suggestions.replaceChildren();
  placeRequest?.abort();
  placeSearch.disabled = false;
  placeSearch.hidden = true;
  placeStatus.textContent = "";
  placeStatus.classList.remove("field-error");
  placeResults.replaceChildren();
  clearSelectedPlace();
}

function queueSearch() {
  clearSearchResults();
  const term = search.value.trim();
  if (term) {
    placeSearch.hidden = false;
    searchTimer = setTimeout(() => findLocations(term, 0), 180);
  }
}

async function findLocations(term, offset, association) {
  const input = association?.input ?? search;
  const target = association?.results ?? suggestions;
  (association ? association.request : searchRequest)?.abort();
  const request = new AbortController();
  if (association) association.request = request;
  else searchRequest = request;
  const isCurrent = () => !request.signal.aborted && input.value.trim() === term &&
    (!association || selectedPlace === association);
  const more = target.querySelector(".replay-more");
  if (more) (more.querySelector("button") ?? more).disabled = true;
  const response = await api.replayLocations(context.dataset.version, term, offset, request.signal);
  if (!isCurrent()) return;
  more?.remove();
  if (!response.ok) {
    const retry = button("重试搜索", () => findLocations(term, offset, association));
    const feedback = el("div", { class: "replay-more" },
      el("p", { class: "field-error", text: errorText(response.error), attrs: { role: "status" } }), retry);
    target.append(feedback);
    if (offset) retry.focus();
    return;
  }
  const { items, hasMore } = response.data;
  if (!items.length && !offset) {
    target.append(el("p", { text: association ? "没有匹配的本地城市或铁路站，请换个关键词。" : "没有匹配的城市或车站。",
      attrs: { role: "status" } }));
    return;
  }
  let firstNewMatch;
  for (const [type, heading] of [["CITY", "城市"], ["STATION", "铁路站"]]) {
    const matches = items.filter((item) => item.type === type);
    if (!matches.length) continue;
    let list = target.querySelector(`[data-location-type="${type}"]`);
    if (!list) {
      list = el("ul", { class: "replay-matches", dataset: { locationType: type },
        attrs: { id: association ? null : `location-${type.toLowerCase()}-matches`, "aria-label": heading } });
      target.append(el("section", { class: "replay-match-group" }, el("h2", { text: heading }), list));
    }
    for (const { city, station } of matches) {
      const stop = station?.station;
      const text = stop ? stationLabel(city, stop) : cityLabel(city);
      const match = button(text, () => {
        if (!target.contains(match) || input.value.trim() !== term || (association && selectedPlace !== association)) return;
        if (association) {
          association.choice?.button.setAttribute("aria-pressed", "false");
          association.choice = { city, stop, button: match };
          match.setAttribute("aria-pressed", "true");
          association.selection.textContent = `待确认：${text}`;
          association.confirm.disabled = placeSearch.disabled;
          return;
        }
        search.value = "";
        clearSearchResults();
        addCity(city, stop);
        search.focus();
      }, association ? { "aria-pressed": "false" } : {});
      match.classList.add("replay-match");
      firstNewMatch ??= match;
      list.append(el("li", {}, match));
    }
  }
  if (hasMore) {
    const next = button("更多结果", () => findLocations(term, offset + items.length, association));
    next.classList.add("replay-more");
    target.append(next);
  }
  if (offset) firstNewMatch?.focus();
}

const placeAddress = ({ city, district, address }) => [city, district, address].filter(Boolean).join(" · ");

function clearSelectedPlace() {
  if (!selectedPlace) return;
  selectedPlace.request?.abort();
  selectedPlace = undefined;
  placeDetails.hidden = true;
  placeDetails.replaceChildren();
  renderMap();
}

function showPlace(place, resultButton) {
  clearSelectedPlace();
  const title = el("h2", { text: place.name, attrs: { tabindex: "-1" } });
  const choices = el("div", { class: "replay-search-results" });
  const selection = el("p", { class: "field-hint", attrs: { role: "status" } });
  const confirm = button("确认并加入行程", () => {
    if (selectedPlace !== association || !association.choice || placeSearch.disabled) return;
    const { city, stop } = association.choice;
    dismissSearch();
    addCity(city, stop);
  }, { disabled: true });
  confirm.classList.replace("button-secondary", "button-primary");
  const clearChoices = () => {
    association.request?.abort();
    association.choice = undefined;
    confirm.disabled = true;
    selection.textContent = "";
    choices.replaceChildren();
  };
  const input = el("input", {
    class: "date-input",
    attrs: { type: "search", id: "place-association-search", value: place.city ?? "", autocomplete: "off",
      required: true, maxlength: 64, placeholder: "输入本地城市、站名或站码" },
    on: {
      input: clearChoices,
      compositionstart: () => {
        association.composing = true;
        clearChoices();
      },
      compositionend: () => { association.composing = false; },
    },
  });
  const runSearch = () => {
    if (association.composing) return;
    clearChoices();
    const term = input.value.trim();
    if (!term) return;
    choices.append(el("p", { class: "replay-more field-hint", text: "正在查询本地城市和铁路站…", attrs: { role: "status" } }));
    findLocations(term, 0, association);
  };
  const submit = el("button", { class: "button button-secondary", text: "查找", attrs: { type: "submit" } });
  const form = el("form", { on: { submit: (event) => { event.preventDefault(); runSearch(); } } },
    el("label", { class: "field-label", text: "关联本地城市或铁路站", attrs: { for: input.id } }),
    el("div", { class: "replay-place-search" }, input, submit));
  const close = () => {
    clearSelectedPlace();
    (resultButton.isConnected ? resultButton : search).focus();
  };
  const association = { place, coord: gcj02ToWgs84(...coordinate(place)), input, results: choices, selection, confirm };
  selectedPlace = association;
  placeDetails.hidden = false;
  placeDetails.append(
    el("div", { class: "replay-place-heading" }, title,
      el("button", { class: "icon-button", html: ICONS.close, attrs: { type: "button", "aria-label": "关闭地点详情" },
        on: { click: close } })),
    el("p", { class: "field-hint", text: placeAddress(place) || "地址未提供" }),
    el("p", { class: "field-hint", text: `高德地点 · ${place.poiId}` }),
    form, choices, selection, confirm);
  title.focus();
  renderMap();
  map?.locatePlace(mapPadding());
  if (input.value) runSearch();
}

async function findPlaces() {
  const term = search.value.trim();
  if (!term || placeSearch.disabled) return;
  const request = new AbortController();
  placeRequest = request;
  placeSearch.disabled = true;
  const oldMatches = placeResults.querySelectorAll(".replay-match");
  for (const match of oldMatches) match.disabled = true;
  if (selectedPlace) selectedPlace.confirm.disabled = true;
  placeStatus.classList.remove("field-error");
  placeStatus.textContent = "正在查询高德地点…";
  const response = await api.searchAmapPlaces(term, request.signal);
  if (request.signal.aborted || search.value.trim() !== term) return;
  placeSearch.disabled = false;
  if (selectedPlace) selectedPlace.confirm.disabled = !selectedPlace.choice;
  if (!response.ok) {
    for (const match of oldMatches) match.disabled = false;
    placeStatus.classList.add("field-error");
    placeStatus.textContent = errorText(response.error);
    return;
  }
  const { items } = response.data;
  if (selectedPlace && !items.some((place) => Object.keys(selectedPlace.place).every((key) => place[key] === selectedPlace.place[key]))) {
    const focusedDetails = placeDetails.contains(document.activeElement);
    clearSelectedPlace();
    if (focusedDetails) placeSearch.focus();
  }
  placeStatus.textContent = items.length ? "高德地点" : "没有找到匹配的高德地点。";
  placeResults.replaceChildren();
  if (!items.length) return;
  const labels = items.map((place) => `${place.name} · ${placeAddress(place)}`);
  placeResults.append(el("ul", { class: "replay-matches", attrs: { "aria-label": "高德地点" } },
    items.map((place, index) => {
      const label = [placeAddress(place), labels.indexOf(labels[index]) !== labels.lastIndexOf(labels[index]) && place.poiId]
        .filter(Boolean).join(" · ");
      const match = button("", () => {
        if (!placeSearch.disabled && placeResults.contains(match) && search.value.trim() === term) showPlace(place, match);
      });
      match.classList.add("replay-match", "replay-place-result");
      match.append(el("strong", { text: place.name }), label && el("span", { class: "field-hint", text: label }));
      return el("li", {}, match);
    })));
}

function planBody(orderedNodes, departureDate, referenceDate, minimumTransferMinutes) {
  return {
    datasetVersion: context.dataset.version, departureDate, referenceDate, minimumTransferMinutes,
    nodes: orderedNodes.map(({ city, arrivalStopId, departureStopId, stayDays }, index) => ({
      cityId: city.cityId, arrivalStopId, departureStopId,
      stayDays: index > 0 && index < orderedNodes.length - 1 ? stayDays : undefined,
    })),
  };
}

async function recalculate() {
  planRequest?.abort();
  expireAiRoute(trips.get(visibleTrip).routeAction);
  plan = undefined;
  geometry = new Map();
  selectedTrain = undefined;
  renderResults();
  renderMap();
  if (!context || nodes.length < 2) {
    if (context) status.textContent = nodes.length ? "再添加一个城市即可规划行程。" : "";
    return;
  }
  if (!departure.validity.valid || !reference.validity.valid ||
      departure.value.length !== 10 || reference.value.length !== 10) {
    status.textContent = "请填写有效的出发日期和参考自然日。";
    return;
  }
  if (!transfer.validity.valid) {
    status.textContent = "请填写最短换乘间隔，行程将自动计算。";
    return;
  }
  if (itinerary.querySelector("input:invalid")) {
    status.textContent = "请为每个停留城市填写有效的停留天数。";
    return;
  }
  const request = new AbortController();
  planRequest = request;
  status.textContent = "正在计算行程…";
  const body = planBody(nodes, departure.value, reference.value, transfer.valueAsNumber);
  const { window } = trips.get(visibleTrip);
  if (window) body.firstDepartureWindow = window;
  const response = await api.replayPlan(body, request.signal);
  if (request.signal.aborted) return;
  if (!response.ok) {
    status.textContent = errorText(response.error);
    status.append(" ", button("重试", () => recalculate()));
    return;
  }
  plan = response.data;
  status.textContent = plan.emptyReason ? "部分行程未匹配。" : "行程已匹配，以下时间为北京时间。";
  renderResults();
  renderMap();
  const requests = plan.legs.flatMap((leg) => leg.trains.map(async ({ trip, referenceServiceDate }, index) => {
    const entry = await api.loadGeometry({
      datasetVersion: context.dataset.version,
      tripId: trip.tripId, referenceServiceDate,
      fromStopId: trip.from.stopId, toStopId: trip.to.stopId,
      boardSequence: trip.boardSequence, alightSequence: trip.alightSequence,
    }, request.signal);
    return [trainKey(leg, index), entry.ok ? entry.data : { status: "ERROR", error: entry.error }];
  }));
  const shapes = await Promise.all(requests);
  if (request.signal.aborted) return;
  geometry = new Map(shapes);
  renderGeometryStatuses();
  renderMap();
}

function renderGeometryStatuses() {
  for (const label of results.querySelectorAll("[data-geometry]")) {
    const shape = geometry.get(label.dataset.geometry);
    label.textContent = !shape ? "正在读取铁路轨迹…" : shape.status === "READY" && shape.points?.length > 1
      ? shape.accuracy === "APPROXIMATE" ? "铁路轨迹（近似截取）" : "铁路轨迹可用"
      : shape.status === "ERROR" ? `轨迹加载失败（${errorText(shape.error)}）`
        : `铁路轨迹缺失${geometryReasons[shape.reason] ? `（${geometryReasons[shape.reason]}）` : ""}`;
  }
}

function showTab(name, focus = false) {
  setCollapsed(false);
  for (const tab of [$("#route-tab"), $("#ai-tab"), $("#drafts-tab")]) {
    const active = tab.id === `${name}-tab`;
    tab.setAttribute("aria-selected", String(active));
    tab.tabIndex = active ? 0 : -1;
    $(`#${tab.getAttribute("aria-controls")}`).hidden = !active;
    if (active && focus) tab.focus();
  }
  if (name === "drafts") renderDrafts();
}

function syncAiInput() {
  const processing = aiTurn?.state.status === "processing";
  aiSend.disabled = !catalogStations.length || processing || !aiInput.value.trim();
  aiCancel.hidden = !processing;
}

function renderAiTurn(state, retry) {
  const labels = {
    processing: state?.phase === "rail" ? "正在匹配历史铁路行程…" : "AI 正在理解行程…",
    needs_input: "待补充行程条件。",
    completed: "本轮已完成。",
    failed: state?.message,
    cancelled: state?.reason === "route_changed" ? "行程已手动修改，已结束本轮。" : "已取消本轮。",
  };
  aiStatus.dataset.state = state?.status ?? "";
  aiStatus.dataset.reason = state?.reason ?? "";
  aiStatus.dataset.calls = state?.calls ?? 0;
  aiStatus.dataset.routeVersion = routeVersion;
  aiStatus.textContent = labels[state?.status] ?? "";
  const canRecover = state?.status === "failed" || state?.status === "cancelled";
  aiRecovery.replaceChildren();
  aiRecovery.hidden = !canRecover;
  if (canRecover) {
    aiRecovery.append(button("重试", retry), button("手动编辑", () => showTab("route", true)));
  }
  syncAiInput();
  renderAiSummary();
}

function editAiNode(node, field) {
  const update = (candidate) => ({ ...candidate, [field]: node[field] });
  let changes;
  if (aiDraft) {
    if (node === nodes[0]) {
      changes = { origin: update(aiDraft.origin?.id === node.id ? aiDraft.origin : node) };
    } else if (node === nodes.at(-1)) {
      changes = { destination: update(aiDraft.destination?.id === node.id ? aiDraft.destination : node),
        suggestion: currentAiDraft().suggestion };
    } else {
      changes = { stops: aiDraft.stops.map((candidate) => candidate.id === node.id ? update(candidate) : candidate) };
    }
  }
  invalidateAi(changes);
}

function invalidateAi(changes, { patchQuery = false } = {}) {
  routeVersion++;
  if (targetTrip !== visibleTrip) changes = undefined;
  aiPreview = undefined;
  if (changes) aiQueryDraft = patchQuery && aiQueryDraft ? { ...aiQueryDraft, ...changes } : undefined;
  if (aiDraft && changes) {
    const unresolved = { ...aiDraft.unresolved };
    for (const end of ["origin", "destination"]) {
      if (end in changes) delete unresolved[end];
    }
    aiDraft = { ...aiDraft, ...changes, unresolved };
    if ("suggestion" in changes) {
      for (const control of aiLog.querySelectorAll("[data-ai-suggestion]")) control.remove();
    }
  }
  if (!aiTurn?.cancel("route_changed")) {
    aiTurn = undefined;
    renderAiTurn();
  }
}

function clearAiPlanActions() {
  for (const control of aiLog.querySelectorAll("[data-ai-suggestion]")) control.remove();
}

function expireAiRoute(action) {
  if (!action) return;
  action.disabled = true;
  action.textContent = "方案已更新";
}

function visibleRoute() {
  return { nodes: [...nodes], plan, geometry, selectedTrain, appliedSuggestion, departureEdited,
    departureDate: departure.value, referenceDate: reference.value, transferValue: transfer.value, status: status.textContent };
}

/* ---------- 本机草稿（FR-SAVE-01） ---------- */

const draftTimeFormat = new Intl.DateTimeFormat("zh-CN", { dateStyle: "short", timeStyle: "short" });

function formatDraftTime(value) {
  const date = new Date(value);
  return Number.isNaN(date.getTime()) ? "" : draftTimeFormat.format(date);
}

function draftNodeSnapshot(node) {
  return {
    cityId: node.city.cityId,
    cityName: node.city.name,
    arrivalStopId: node.arrivalStopId,
    departureStopId: node.departureStopId,
    stayDays: node.stayDays,
  };
}

function currentPlanSnapshot() {
  return {
    nodes: nodes.map(draftNodeSnapshot),
    startDate: departure.value,
    departureDate: departure.value,
    referenceDate: reference.value,
    minimumTransferMinutes: transfer.validity.valid ? transfer.valueAsNumber : undefined,
  };
}

function normalizeDraftNode(node) {
  if (!node || typeof node !== "object") {
    return { cityId: "", cityName: "", arrivalStopId: "", departureStopId: "", stayDays: "" };
  }
  return {
    cityId: node.cityId ?? node.city?.cityId ?? "",
    cityName: node.cityName ?? node.city?.name ?? "",
    arrivalStopId: node.arrivalStopId ?? node.stationId ?? "",
    departureStopId: node.departureStopId ?? node.stationId ?? "",
    stayDays: Number.isFinite(node.stayDays) ? node.stayDays : "",
  };
}

function normalizedDraftPlan(plan = {}) {
  const source = Array.isArray(plan.nodes) ? plan.nodes : [];
  return {
    nodes: source.map((node, index) => {
      const normalized = normalizeDraftNode(node);
      const last = index === source.length - 1;
      if (index === 0) normalized.arrivalStopId = "";
      if (last) normalized.departureStopId = "";
      if (index === 0 || last) normalized.stayDays = "";
      else normalized.stayDays = Number.isFinite(normalized.stayDays) ? normalized.stayDays : 1;
      return normalized;
    }),
    departureDate: plan.departureDate ?? plan.startDate ?? "",
    referenceDate: plan.referenceDate ?? "",
    minimumTransferMinutes: Number.isFinite(plan.minimumTransferMinutes) ? plan.minimumTransferMinutes : "",
  };
}

function draftSignature(plan) {
  return JSON.stringify(normalizedDraftPlan(plan));
}

function hasWorkspaceContent() {
  return nodes.length > 0;
}

/* 草稿身份按趟保存：同一趟更新同一条，不同趟各存各的。 */
function visibleDraftId() {
  return trips.get(visibleTrip)?.draftId;
}

function visibleDraftSignature() {
  return trips.get(visibleTrip)?.draftSignature;
}

function setVisibleDraftIdentity(draftId, signature) {
  const trip = trips.get(visibleTrip);
  if (!trip) return;
  if (draftId) trip.draftId = draftId;
  else delete trip.draftId;
  if (signature) trip.draftSignature = signature;
  else delete trip.draftSignature;
}

function clearVisibleDraftIdentity() {
  setVisibleDraftIdentity(undefined, undefined);
}

/* 同一草稿 ID 在会话内只允许一个趟次持有：写入身份前先释放其他趟的旧绑定，
   避免旧趟凭同一 ID 静默覆盖较新的存档。 */
function claimDraftIdentity(draftId, signature) {
  if (draftId) {
    for (const [number, trip] of trips) {
      if (number !== visibleTrip && trip.draftId === draftId) {
        delete trip.draftId;
        delete trip.draftSignature;
      }
    }
  }
  setVisibleDraftIdentity(draftId, signature);
}

function clearDraftIdentity(draftId) {
  for (const trip of trips.values()) {
    if (trip.draftId && trip.draftId === draftId) {
      delete trip.draftId;
      delete trip.draftSignature;
    }
  }
}

function isWorkspaceDirty() {
  if (!hasWorkspaceContent()) return false;
  if (!visibleDraftId()) return true;
  return draftSignature(currentPlanSnapshot()) !== visibleDraftSignature();
}

function setDraftSaveStatus(text, error = false) {
  draftSaveStatus.textContent = text;
  draftSaveStatus.dataset.tone = error ? "error" : "muted";
}

function setDraftsStatus(text, error = false) {
  draftsStatus.textContent = text;
  draftsStatus.dataset.tone = error ? "error" : "muted";
  draftsStatus.setAttribute("role", error ? "alert" : "status");
}

function draftChain(plan = {}) {
  return (Array.isArray(plan.nodes) ? plan.nodes : [])
    .map((node) => node?.cityName ?? node?.city?.name ?? "")
    .filter(Boolean)
    .join(" → ");
}

function draftMeta(draft) {
  const plan = draft.plan ?? {};
  const conditions = [
    plan.departureDate ?? plan.startDate,
    plan.referenceDate && `参考 ${plan.referenceDate}`,
    Number.isFinite(plan.minimumTransferMinutes) && `换乘 ${plan.minimumTransferMinutes} 分钟`,
  ].filter(Boolean);
  return [draftChain(plan), ...conditions, formatDraftTime(draft.updatedAt)].filter(Boolean).join(" · ");
}

function renderDrafts() {
  draftsList.replaceChildren();
  setDraftsStatus("");
  const storage = draftStorageStatus();
  if (storage === "unavailable") {
    draftsList.append(el("div", { class: "empty-state" },
      el("p", { class: "state-note", text: "浏览器本地存储不可用，无法保存或打开本机草稿。" })));
    return;
  }
  if (storage === "corrupt") {
    draftsList.append(el("div", { class: "empty-state" },
      el("p", { class: "state-note", text: "本机草稿数据无法读取，可能已损坏。" }),
      el("div", { class: "state-action" }, button("清除损坏数据", () => {
        openModal({
          title: "清除损坏的本机草稿数据？",
          body: el("p", { class: "state-note", text: "这些数据已经无法读取，清除后不会影响当前行程。" }),
          actions: [
            { label: "取消", variant: "secondary" },
            { label: "清除", variant: "primary", onClick: () => {
              const result = clearDrafts();
              if (!result.ok) {
                setDraftsStatus(errorText(result.error), true);
                return false;
              }
              renderDrafts();
              refreshDraftAvailability();
              setDraftsStatus("已清除损坏的本机草稿数据。");
            } },
          ],
        });
      }))));
    return;
  }
  const drafts = listDrafts();
  if (storage === "mixed") {
    const invalid = invalidDraftCount();
    setDraftsStatus(`有 ${invalid} 条草稿记录无法读取，原数据已保留。`, true);
    draftsList.append(el("div", { class: "state-action" }, button("清理损坏记录", () => {
      openModal({
        title: "清理无法读取的草稿记录？",
        body: el("p", { class: "state-note", text: `将删除 ${invalid} 条无法读取的记录，保留全部可读草稿。` }),
        actions: [
          { label: "取消", variant: "secondary" },
          { label: "清理", variant: "primary", onClick: () => {
            const result = clearInvalidDrafts();
            if (!result.ok) {
              setDraftsStatus(errorText(result.error), true);
              return false;
            }
            renderDrafts();
            setDraftsStatus(`已清理 ${result.removed} 条无法读取的记录。`);
          } },
        ],
      });
    })));
  }
  if (!drafts.length) {
    draftsList.append(el("div", { class: "empty-state" },
      el("p", { class: "state-note", text: "暂无本机草稿。在「路线」里暂存当前行程后会显示在这里。" })));
    return;
  }
  const list = el("ul", { class: "trip-list" });
  for (const draft of drafts) {
    const title = draft.title || "未命名行程";
    const main = el("button", {
      class: "trip-main",
      attrs: { type: "button", "data-testid": "draft-open", "data-draft-id": draft.draftId },
      on: { click: () => requestOpenDraft(draft) },
    },
      el("span", { class: "trip-title", text: title }),
      el("span", { class: "trip-meta", text: draftMeta(draft) }));
    const discard = el("button", {
      class: "icon-button",
      html: ICONS.trash,
      attrs: { type: "button", "aria-label": `丢弃 ${title}`, title: "丢弃",
        "data-testid": "draft-discard", "data-draft-id": draft.draftId },
      on: { click: () => requestDiscardDraft(draft) },
    });
    list.append(el("li", { class: "trip-row", dataset: { testid: "draft-row", draftId: draft.draftId } },
      main, el("div", { class: "trip-actions" }, discard)));
  }
  draftsList.append(list);
}

function saveCurrentDraft({ quiet = false } = {}) {
  if (!context) {
    setDraftSaveStatus("历史数据仍在加载，暂时无法暂存。", true);
    return false;
  }
  if (!nodes.length) {
    setDraftSaveStatus("还没有可暂存的城市。", true);
    return false;
  }
  const snapshot = currentPlanSnapshot();
  const result = saveDraft({ ...snapshot, draftId: visibleDraftId() ?? undefined });
  if (!result.ok) {
    setDraftSaveStatus(errorText(result.error), true);
    return false;
  }
  /* 身份记录在所属趟上，切到另一趟再暂存不会改写这一趟的草稿。 */
  claimDraftIdentity(result.draft.draftId, draftSignature(result.draft.plan));
  renderDrafts();
  setDraftSaveStatus(`已暂存到本机 · ${formatDraftTime(result.draft.updatedAt)}`);
  if (!quiet) setDraftsStatus(`已暂存「${result.draft.title}」。`);
  return true;
}

function requestOpenDraft(draft) {
  const latest = getDraft(draft.draftId) ?? draft;
  if (!hasWorkspaceContent() || (latest.draftId === visibleDraftId() && !isWorkspaceDirty())) {
    restoreDraft(latest);
    return;
  }
  const error = el("p", { class: "field-error", attrs: { role: "alert" } });
  error.hidden = true;
  const modal = openModal({
    title: "打开这个本机草稿？",
    description: latest.title || "未命名行程",
    body: el("div", {},
      el("p", { class: "state-note", text: isWorkspaceDirty()
        ? "当前行程还有未暂存的修改。打开草稿会替换当前路线和日期。"
        : "打开草稿会替换当前路线和日期。" }),
      error),
    actions: [
      { label: "取消", variant: "secondary" },
      { label: "先暂存当前行程", variant: "secondary", onClick: () => {
        error.hidden = true;
        if (!saveCurrentDraft({ quiet: true })) {
          /* 暂存失败时留在当前弹窗里说明原因，不把用户丢回隐藏的路线页。 */
          error.textContent = draftSaveStatus.textContent || "暂存失败，当前修改仍保留。";
          error.hidden = false;
          return false;
        }
        /* 保存后再取一次存储中的最新快照，避免打开保存前的旧对象。 */
        const saved = getDraft(draft.draftId) ?? draft;
        const restored = restoreDraft(saved);
        closeModal({ restoreFocus: false });
        if (!restored) showTab("drafts", true);
        return false;
      } },
      { label: "替换并打开", variant: "primary", onClick: () => {
        const restored = restoreDraft(latest);
        closeModal({ restoreFocus: false });
        if (!restored) showTab("drafts", true);
        return false;
      } },
    ],
  });
  return modal;
}

function draftCityFor(node) {
  if (!node || typeof node !== "object") return undefined;
  const cityId = node.cityId ?? node.city?.cityId;
  if (cityId && cities.has(cityId)) return cities.get(cityId);
  const name = node.cityName ?? node.city?.name;
  if (!name) return undefined;
  const matches = [...cities.values()].filter((city) => city.name === name);
  return matches.length === 1 ? matches[0] : undefined;
}

function restoreDraft(draft) {
  if (!cities.size) {
    setDraftsStatus("城市目录仍在加载，请稍后再打开草稿。", true);
    return false;
  }
  const savedNodes = Array.isArray(draft.plan?.nodes) ? draft.plan.nodes : [];
  if (!savedNodes.length) {
    setDraftsStatus("这个草稿没有可恢复的城市。", true);
    return false;
  }
  const ordered = [];
  const missing = [];
  savedNodes.forEach((saved, index) => {
    const city = draftCityFor(saved);
    if (!city) {
      missing.push(saved?.cityName ?? saved?.city?.name ?? `第 ${index + 1} 个城市`);
      return;
    }
    const stationId = saved.stationId ?? undefined;
    const last = index === savedNodes.length - 1;
    ordered.push({
      id: nextNodeId++,
      city,
      arrivalStopId: index === 0 ? undefined : (saved.arrivalStopId ?? stationId),
      departureStopId: last ? undefined : (saved.departureStopId ?? stationId),
      stayDays: index > 0 && !last ? (Number.isFinite(saved.stayDays) ? saved.stayDays : 1) : undefined,
    });
  });
  if (missing.length) {
    setDraftsStatus(`草稿中的城市「${missing.join("、")}」不在当前数据目录，无法打开。`, true);
    return false;
  }

  planRequest?.abort();
  planRequest = undefined;
  invalidateAi();
  if (targetTrip !== visibleTrip) selectAiTarget(visibleTrip);
  const trip = trips.get(visibleTrip);
  delete trip.route;
  Object.assign(trip, { aiDraft: undefined, aiQueryDraft: undefined, aiPreview: undefined,
    transfer: undefined, window: undefined, preference: undefined });
  aiDraft = undefined;
  aiQueryDraft = undefined;
  aiPreview = undefined;
  clearAiPlanActions();
  renderAiSummary();

  nodes.splice(0, nodes.length, ...ordered);
  plan = undefined;
  geometry = new Map();
  selectedTrain = undefined;
  appliedSuggestion = undefined;
  departureEdited = true;
  departure.value = draft.plan.departureDate || draft.plan.startDate || context.defaultReferenceServiceDate;
  reference.value = draft.plan.referenceDate || context.defaultReferenceServiceDate;
  transfer.value = Number.isFinite(draft.plan.minimumTransferMinutes) ? draft.plan.minimumTransferMinutes : "";
  /* 换乘条件同时写回趟状态，让同一趟的 AI 查询沿用恢复值。 */
  if (Number.isFinite(draft.plan.minimumTransferMinutes)) trip.transfer = draft.plan.minimumTransferMinutes;
  else delete trip.transfer;
  status.textContent = "";
  claimDraftIdentity(draft.draftId, draftSignature(currentPlanSnapshot()));
  renderNodes();
  renderResults();
  renderMap();
  for (const { city } of nodes) if (!stationLists.has(city.cityId)) loadStations(city.cityId);
  showTab("route", true);
  recalculate();
  renderDrafts();
  setDraftsStatus(`已打开「${draft.title || "未命名行程"}」。`);
  return true;
}

function requestDiscardDraft(draft) {
  openModal({
    title: "丢弃这个本机草稿？",
    description: draft.title || "未命名行程",
    body: el("p", { class: "state-note", text: "只删除这个浏览器保存的草稿，不影响当前正在编辑的行程。" }),
    actions: [
      { label: "取消", variant: "secondary" },
      { label: "丢弃", variant: "primary", onClick: () => {
        const result = removeDraft(draft.draftId);
        if (!result.ok) {
          setDraftsStatus(errorText(result.error), true);
          return false;
        }
        clearDraftIdentity(draft.draftId);
        renderDrafts();
        setDraftsStatus(`已丢弃「${draft.title || "未命名行程"}」。`);
      } },
    ],
  });
}

function refreshDraftAvailability() {
  const unavailable = draftStorageStatus() === "unavailable";
  saveDraftButton.disabled = unavailable;
  if (unavailable) setDraftSaveStatus("浏览器本地存储不可用，无法暂存。", true);
}


function selectAiTarget(number) {
  if (number === targetTrip) return;
  Object.assign(trips.get(targetTrip), { aiDraft, aiQueryDraft, aiPreview });
  targetTrip = number;
  ({ aiDraft, aiQueryDraft, aiPreview } = trips.get(number));
  clearAiPlanActions();
}

function selectVisibleTrip(number) {
  if (number === visibleTrip) return;
  planRequest?.abort();
  planRequest = undefined;
  clearSelectedPlace();
  trips.get(visibleTrip).route = visibleRoute();
  visibleTrip = number;
  const route = trips.get(number).route;
  nodes.splice(0, nodes.length, ...(route?.nodes ?? []));
  plan = route?.plan;
  geometry = route?.geometry ?? new Map();
  selectedTrain = route?.selectedTrain;
  appliedSuggestion = route?.appliedSuggestion;
  departureEdited = route?.departureEdited ?? false;
  departure.value = route?.departureDate ?? context.defaultReferenceServiceDate;
  reference.value = route?.referenceDate ?? context.defaultReferenceServiceDate;
  transfer.value = route?.transferValue ?? "";
  status.textContent = route?.status ?? "";
}

function currentAiDraft(newItinerary = false, number = visibleTrip) {
  const trip = trips.get(number);
  const route = number === visibleTrip ? visibleRoute() : trip.route;
  const ordered = newItinerary ? [] : route?.nodes ?? [];
  const chosenDate = !newItinerary && (route?.departureEdited || ordered.length > 1) ? route.departureDate : null;
  const destination = ordered.length > 1 ? ordered.at(-1) : null;
  return {
    origin: ordered[0], destination, stops: ordered.slice(1, -1), targetTrip: number,
    pendingStops: [], unresolved: {},
    departureDate: chosenDate, referenceDate: route?.referenceDate ?? context?.defaultReferenceServiceDate,
    tripTransfer: trip.transfer, window: trip.window, tripPreference: trip.preference,
    minimumTransferMinutes: trip.transfer ?? sessionTransfer,
    preference: trip.preference ?? sessionPreference,
    suggestion: destination === route?.appliedSuggestion?.node ? route?.appliedSuggestion : null,
  };
}

function describeAiNode(node) {
  if (!node) return null;
  const codes = [node.arrivalStopId, node.departureStopId].filter(Boolean);
  const labels = [...new Set(codes)].map((code) => stations.get(code)?.stopName ?? code);
  return `${node.city.name}${labels.length ? `（${labels.join("、")}）` : ""}`;
}

function renderAiSummary() {
  const draft = aiQueryDraft ?? aiDraft ?? currentAiDraft(false, targetTrip);
  const summary = $("#ai-summary");
  const route = [describeAiNode(draft.origin), ...draft.stops.map((node) =>
    `${describeAiNode(node)}停留 ${node.stayDays ?? 1} 天`), describeAiNode(draft.destination)].filter(Boolean).join(" → ");
  const labels = [trips.size > 1 && `第 ${targetTrip} 趟`, route, draft.departureDate && `出发 ${draft.departureDate}`,
    draft.departureDate && draft.referenceDate && `历史参考日 ${draft.referenceDate}`,
    draft.minimumTransferMinutes && `最短换乘 ${draft.minimumTransferMinutes} 分钟`,
    draft.window?.earliest && `首班不早于 ${draft.window.earliest}`,
    draft.window?.latest && `首班不晚于 ${draft.window.latest}`,
    draft.preference && `偏好 ${draft.preference}`,
    draft.suggestion?.node && `建议目的城市 ${draft.suggestion.node.city.name}`].filter(Boolean);
  summary.hidden = !labels.length;
  summary.querySelector("summary").textContent = aiQueryDraft ? "待查询条件" : aiDraft ? "待规划条件" : "已知行程条件";
  summary.querySelector("p").textContent = labels.join(" · ");
}

function resolveAiPlace(value, cityOnly = false) {
  const cityName = (name) => name.replace(/(?:市|地区|盟)$/, "");
  const cityMatches = [...cities.values()].filter(({ name }) => cityName(name) === cityName(value));
  if (cityOnly) return cityMatches.length === 1 ? { city: cityMatches[0] } : null;
  const codeMatches = catalogStations.filter(({ station }) => station.stopId === value.toUpperCase());
  const stationMatches = codeMatches.length ? codeMatches : catalogStations.filter(({ station }) =>
    stripStationSuffix(station.stopName) === stripStationSuffix(value));
  const useStation = codeMatches.length || value.endsWith("站") || !cityMatches.length;
  if (!useStation && cityMatches.length === 1) return { city: cityMatches[0] };
  if (!useStation || stationMatches.length !== 1) return null;
  const { cityId, station } = stationMatches[0];
  const city = cities.get(cityId);
  if (!city) return null;
  stations.set(station.stopId, station);
  return { city, arrivalStopId: station.stopId, departureStopId: station.stopId };
}

function addAiMessage(role, text, action) {
  const entry = el("div", { class: "ai-message", dataset: { role } },
    el("div", { class: "ai-bubble", text }), action);
  aiLog.append(entry);
  aiLog.scrollTop = aiLog.scrollHeight;
  return entry;
}

function isConditionalAiDraft(draft) {
  return draft.continueWhen || draft.alternatives?.length;
}

function explainAiPlan(number) {
  const route = number === visibleTrip ? visibleRoute() : trips.get(number).route;
  const { plan, geometry } = route ?? {};
  const trains = plan?.legs.flatMap((leg) => leg.trains.map((train, index) => {
    const { trip, departureDateTime, arrivalDateTime } = train;
    const shape = geometry.get(trainKey(leg, index));
    const track = !shape ? "轨迹仍在读取" : shape.status === "ERROR" ? "轨迹读取失败"
      : shape.status === "READY" && shape.points?.length > 1
        ? shape.accuracy === "APPROXIMATE" ? "轨迹为近似截取" : "轨迹可用"
        : geometryReasons[shape.reason] ?? "轨迹缺失";
    return `${trip.trainName}：${clock(departureDateTime)} ${trip.from.stopName} → ${clock(arrivalDateTime)} ${trip.to.stopName}（${track}）`;
  }));
  if (!trains?.length) return "当前行程没有已匹配的铁路区间可供解释。";
  return [
    `历史数据版本 ${plan.datasetVersion}。`,
    plan.emptyReason && "部分区间未匹配，以下为已匹配区间。",
    ...trains,
  ].filter(Boolean).join("\n");
}

function routeAiIntent(intent) {
  const rules = intent.railPreferences ?? {};
  switch (intent.operation) {
    case "GREETING":
      addAiMessage("assistant", "你好！我可以帮你规划铁路行程。");
      return;
    case "OUT_OF_SCOPE":
      addAiMessage("assistant", "我可以协助规划铁路行程、查看已匹配的方案或识别停留景点需求。");
      return;
    case "ATTRACTIONS":
      addAiMessage("assistant", "规划师暂未接入停留景点查询。");
      return;
    case "QUERY":
    case "COMPARE":
    case "CREATE":
    case "MODIFY":
    case "EXPLAIN":
      break;
    default:
      throw new AiTurnError("service_error", "AI 未返回可识别的回合类型，请重试。");
  }

  const requested = rules.targetTrip ?? targetTrip;
  const next = trips.size + 1;
  const newTrip = requested === 0 || (!trips.has(requested) && requested === next);
  if ((!newTrip && !trips.has(requested)) || (newTrip && ["MODIFY", "EXPLAIN"].includes(intent.operation))) {
    addAiMessage("assistant", "你想处理会话里的哪一趟行程？请给出趟次或起终点。");
    return { inputRequired: true };
  }
  if (newTrip) trips.set(next, {});
  selectAiTarget(newTrip ? next : requested);
  if (intent.operation === "EXPLAIN") {
    addAiMessage("assistant", explainAiPlan(targetTrip));
    return;
  }

  const queryOnly = intent.operation === "QUERY" || intent.operation === "COMPARE";
  if (intent.boundary !== (queryOnly ? "QUERY_ONLY" : "ITINERARY_CHANGE")) {
    throw new AiTurnError("service_error", "AI 未返回与回合类型一致的操作范围，请重试。");
  }
  if (!queryOnly && aiQueryDraft && !Object.entries(rules).some(([key, value]) => key !== "targetTrip" && value) &&
      !isConditionalAiDraft(intent) && !intent.stops.length && [
    intent.origin, intent.destination, intent.region, intent.departureDate,
    intent.referenceDate, intent.minimumTransferMinutes, intent.preference,
  ].every((value) => value == null)) {
    if (intent.operation === "MODIFY" && aiPreview?.previewVersion === routeVersion) {
      const selected = { ...aiPreview, operation: intent.operation, boundary: intent.boundary,
        continueWhen: null, alternatives: [] };
      aiQueryDraft = aiPreview = undefined;
      aiDraft = selected;
      return selected;
    }
    addAiMessage("assistant", "当前查询没有可应用的候选方案。");
    return;
  }
  const creating = intent.operation === "CREATE";
  const previous = queryOnly ? aiQueryDraft : creating && aiDraft?.operation !== "CREATE" ? undefined : aiDraft;
  const draft = mergeIntent(previous ?? currentAiDraft(creating, targetTrip), intent, resolveAiPlace);
  mergeAiPreferences(draft, intent, rules);
  const sameOperation = previous?.operation === intent.operation;
  draft.operation = intent.operation;
  draft.boundary = intent.boundary;
  draft.continueWhen = intent.continueWhen ?? (intent.alternatives?.length === 0 || !sameOperation
    ? null : previous.continueWhen);
  draft.alternatives = intent.alternatives ?? (sameOperation ? previous.alternatives : null);
  aiPreview = undefined;
  if (queryOnly) aiQueryDraft = draft;
  else {
    aiQueryDraft = undefined;
    aiDraft = draft;
  }
  return draft;
}

function mergeAiPreferences(draft, intent, rules) {
  const trip = trips.get(targetTrip);
  // Clear the confirmed fallback as well as the draft, so revisiting this trip cannot revive a cleared value.
  const clearTripRule = (key, field) => {
    delete trip[key];
    delete draft[field];
    if (aiDraft) delete aiDraft[field];
    if (aiQueryDraft) delete aiQueryDraft[field];
  };
  const transferValue = intent.minimumTransferMinutes;
  const preference = intent.preference;
  if (rules.clearWindow && rules.clarification !== "WINDOW") clearTripRule("window", "window");
  if (rules.earliest || rules.latest) {
    const next = draft.windowConflict ? {} : { ...draft.window };
    if (rules.earliest) next.earliest = rules.earliest;
    if (rules.latest) next.latest = rules.latest;
    draft.window = next;
  }
  if (rules.clarification !== "TRANSFER") {
    if (rules.sessionTransfer) {
      if (rules.clearTransfer) sessionTransfer = undefined;
      if (transferValue != null) sessionTransfer = transferValue;
    } else {
      if (rules.clearTransfer) clearTripRule("transfer", "tripTransfer");
      if (transferValue != null) draft.tripTransfer = transferValue;
    }
  }
  if (rules.sessionPreference) {
    if (preference != null) sessionPreference = preference || undefined;
  } else if (preference != null) {
    if (!preference) clearTripRule("preference", "tripPreference");
    else draft.tripPreference = preference;
  }
  if (rules.clearWindow || rules.earliest || rules.latest) draft.windowConflict = false;
  if (rules.clearTransfer || transferValue != null) draft.transferConflict = false;
  if (rules.clarification === "WINDOW") draft.windowConflict = true;
  if (rules.clarification === "TRANSFER") draft.transferConflict = true;
  draft.minimumTransferMinutes = (rules.clarification !== "TRANSFER" ? transferValue : null)
    ?? draft.tripTransfer ?? sessionTransfer;
  draft.preference = draft.tripPreference ?? sessionPreference;
  draft.collectOnly = rules.collectOnly;
}

function resolveRailAlternatives(draft, missing) {
  if (!draft.continueWhen) return [];
  if (!draft.alternatives?.length) {
    missing.push("首查无匹配时，你允许改查哪个日期或车站？");
    return [];
  }
  const endpoint = (value, end, stationField) => {
    if (!value) return undefined;
    const resolved = resolveAiPlace(value);
    if (resolved) return { cityId: resolved.city.cityId, stopId: resolved[stationField] };
    missing.push(`未能唯一匹配备选${end}「${value}」，请给出具体城市或站码。`);
  };
  return draft.alternatives.map(({ departureDate, origin, destination }) => ({
    departureDate,
    origin: endpoint(origin, "起点", "departureStopId"),
    destination: endpoint(destination, "终点", "arrivalStopId"),
  }));
}

async function requestAiDraft(draft, turn) {
  const { coverageStart, coverageEnd } = context.dataset;
  if (draft.referenceDate && (draft.referenceDate < coverageStart || draft.referenceDate > coverageEnd)) {
    throw new AiTurnError("date_outside_coverage", `历史参考日超出数据范围。请选择 ${coverageStart} 至 ${coverageEnd} 内的日期。`);
  }
  const missing = questions(draft, coverageStart, coverageEnd);
  if (draft.windowConflict || (draft.window?.earliest && draft.window.latest && draft.window.earliest > draft.window.latest)) {
    missing.push("首班车时段有冲突或跨午夜。请确认实际出发日期，以及该日的北京时间范围。");
  }
  if (draft.transferConflict) missing.push("请确认一个最短换乘间隔（正整数分钟）。");
  const alternatives = resolveRailAlternatives(draft, missing);
  const query = draft.boundary === "QUERY_ONLY";
  const suggested = draft.suggestion?.node;
  const suggestionText = suggested ? `建议以${suggested.city.name}为目的城市，可更换。` : "";
  for (const control of aiLog.querySelectorAll("[data-ai-suggestion]")) control.remove();
  if (missing.length) {
    const choose = suggested && !draft.suggestion.applied && button(`采用${suggested.city.name}`, () => {
      if ((aiQueryDraft ?? aiDraft) !== draft || aiTurn?.state.status === "processing") return;
      runAi(null, { ...draft, destination: suggested, suggestion: { ...draft.suggestion, applied: true } });
    }, { "data-ai-suggestion": "" });
    if (query) aiQueryDraft = draft;
    else aiDraft = draft;
    addAiMessage("assistant", [suggestionText, ...missing].join("\n"), choose);
    return null;
  }

  const ordered = [draft.origin, ...draft.stops, draft.destination];
  const primary = planBody(ordered, draft.departureDate, draft.referenceDate, draft.minimumTransferMinutes);
  if (draft.window) primary.firstDepartureWindow = draft.window;
  draft.dispatch = { operation: draft.operation, boundary: draft.boundary, primary,
    continueWhen: draft.continueWhen, alternatives, targetTrip: draft.targetTrip, preference: draft.preference };
  return requestAiRailTurn(api, turn, draft.dispatch);
}

const cityNameFor = (id) => cities.get(id)?.name;
const invalidRailReceipt = () => new AiTurnError("invalid_receipt", formatAiRailResult({ reason: "invalid_receipt" }, cityNameFor));

function draftFromRailRequest(draft, request) {
  const previous = [draft.origin, ...draft.stops, draft.destination];
  const ordered = request.nodes.map(({ cityId, arrivalStopId, departureStopId, stayDays }, index) => {
    const city = cities.get(cityId);
    if (!city) throw invalidRailReceipt();
    return { id: previous[index]?.city.cityId === cityId ? previous[index].id : undefined,
      city, arrivalStopId: arrivalStopId ?? undefined, departureStopId: departureStopId ?? undefined,
      stayDays: stayDays ?? undefined };
  });
  const { departureDate, referenceDate, minimumTransferMinutes } = request;
  const destination = ordered.at(-1);
  const suggestion = draft.suggestion?.node?.city.cityId === destination.city.cityId ? draft.suggestion : undefined;
  return { ...draft, origin: ordered[0], stops: ordered.slice(1, -1), destination, suggestion,
    departureDate, referenceDate, minimumTransferMinutes };
}

function applyAiDraft(candidate, { draft, request, receipt }) {
  const { planVersion } = candidate;
  const selected = draftFromRailRequest(draft, request);
  const ordered = [selected.origin, ...selected.stops, selected.destination];
  const number = draft.targetTrip;
  const text = formatAiRailResult({ receipt, reason: "goal_reached", applied: true,
    recommendation: draft.recommendation }, cityNameFor);
  const trip = trips.get(number);

  selectVisibleTrip(number);
  planRequest?.abort();
  planRequest = undefined;
  nodes.splice(0, nodes.length, ...ordered.map((node) => node.id ? node : { ...node, id: nextNodeId++ }));
  Object.assign(trip, { preference: selected.tripPreference, transfer: selected.tripTransfer,
    window: selected.window });
  appliedSuggestion = selected.suggestion && { ...selected.suggestion, node: nodes.at(-1) };
  aiDraft = undefined;
  aiQueryDraft = undefined;
  aiPreview = undefined;
  departureEdited = true;
  departure.value = selected.departureDate;
  reference.value = selected.referenceDate;
  transfer.value = selected.minimumTransferMinutes;
  plan = { ...candidate.plan, planVersion };
  geometry = candidate.geometry;
  selectedTrain = undefined;
  status.textContent = "行程已匹配，以下时间为北京时间。";
  routeVersion++;
  clearAiPlanActions();
  renderNodes();
  renderResults();
  renderMap();
  for (const { city } of nodes) if (!stationLists.has(city.cityId)) loadStations(city.cityId);
  expireAiRoute(trip.routeAction);
  const routeAction = button("查看路线", () => {
    const currentPlan = visibleTrip === number ? plan : trip.route?.plan;
    if (currentPlan?.planVersion !== planVersion) {
      expireAiRoute(routeAction);
      return;
    }
    if (visibleTrip !== number || targetTrip !== number) {
      invalidateAi();
      selectAiTarget(number);
      selectVisibleTrip(number);
      renderNodes();
      renderResults();
      renderMap();
      renderAiSummary();
    }
    showTab("route", true);
  }, { "data-ai-route": "" });
  trip.routeAction = routeAction;
  const reply = addAiMessage("assistant", trips.size > 1 ? `第 ${number} 趟\n${text}` : text, routeAction);
  reply.dataset.planVersion = planVersion;
}

const acceptAiPlan = createAiPlanApplication({
  getCurrentTurn: () => aiTurn,
  getRouteVersion: () => routeVersion,
  getDatasetVersion: () => context.dataset.version,
  apply: applyAiDraft,
});

function settleAiRailResult(turn, draft, result) {
  const { action, reason, request, receipt, recommendation } = result;
  const authorization = { operation: draft.operation, boundary: draft.boundary };
  if (typeof reason !== "string" || !reason || result.targetTrip !== draft.targetTrip || targetTrip !== draft.targetTrip ||
      !matchesRailDispatch(result, draft.dispatch)) throw invalidRailReceipt();
  if (receipt && (receipt.requestId !== turn.state.id || receipt.itineraryVersion !== turn.state.routeVersion ||
      receipt.operation !== authorization.operation || receipt.boundary !== authorization.boundary ||
      receipt.datasetVersion !== context.dataset.version)) throw invalidRailReceipt();
  if (action === "APPLY" || action === "PREVIEW") {
    if (reason !== "goal_reached" || action !== (draft.boundary === "QUERY_ONLY" ? "PREVIEW" : "APPLY")) {
      throw invalidRailReceipt();
    }
    const segmentIds = Array.isArray(receipt?.geometries) && receipt.geometries.map(({ segment }) =>
      [segment?.tripId, segment?.referenceServiceDate, segment?.boardSequence, segment?.alightSequence]);
    if (draft.previewSegments && JSON.stringify(segmentIds) !== JSON.stringify(draft.previewSegments)) {
      throw new AiTurnError("invalid_receipt", "这次核对的车次与原候选不同，请重新查询后再确认。");
    }
    draft.recommendation = recommendation;
    const accepted = acceptAiPlan({ turn, receipt, authorization, request, draft });
    if (accepted.status === "ignored") throw invalidRailReceipt();
    if (accepted.status === "preview") {
      aiPreview = { ...draftFromRailRequest(draft, request), previewSegments: segmentIds, previewVersion: routeVersion };
      const text = formatAiRailResult({ receipt, reason, recommendation }, cityNameFor);
      const reply = addAiMessage("assistant", trips.size > 1 ? `第 ${targetTrip} 趟\n${text}` : text);
      reply.dataset.planVersion = accepted.candidate.planVersion;
    }
    turn.complete();
    return;
  }

  if (action === "END" && (reason === "user_cancelled" || reason === "route_changed")) {
    turn.cancel(reason);
    return;
  }
  const needsInput = action === "ASK";
  if (!needsInput && action !== "EXPLAIN" && action !== "END") throw invalidRailReceipt();
  const details = formatAiRailResult({ receipt, reason, needsInput, conditions: draft.dispatch.primary }, cityNameFor);
  const message = trips.size > 1 ? `第 ${targetTrip} 趟\n${details}` : details;
  if (needsInput) {
    addAiMessage("assistant", message);
    turn.needsInput(reason);
  } else {
    throw new AiTurnError(reason, message);
  }
}

async function runAi(message, acceptedDraft) {
  if (aiTurn?.state.status === "processing" || !catalogStations.length || (!message && !acceptedDraft)) return;
  const inputValue = aiInput.value;
  let draft = acceptedDraft;
  let turn;
  const retry = () => {
    if (aiTurn !== turn) return;
    const edited = aiInput.value.trim();
    if (edited && edited !== message) runAi(edited);
    else if (turn.state.reason === "route_changed") runAi(message, message ? undefined : aiQueryDraft ?? aiDraft);
    else runAi(message, (aiQueryDraft ?? aiDraft) === draft ? draft : acceptedDraft);
  };
  turn = createAiTurn({ id: crypto.randomUUID(), routeVersion, onChange: (state) => {
    if (aiTurn === turn) renderAiTurn(state, retry);
  } });
  aiTurn = turn;
  renderAiTurn(turn.state, retry);
  const current = () => {
    if (aiTurn !== turn || turn.state.routeVersion !== routeVersion) {
      turn.cancel("route_changed");
      return false;
    }
    return turn.isActive();
  };
  if (message && lastUnanswered !== message) addAiMessage("user", message);
  if (message) lastUnanswered = message;
  try {
    if (!draft) {
      const known = aiQueryDraft ?? aiDraft ?? currentAiDraft(false, targetTrip);
      const response = await turn.call("intent", (signal) => api.aiIntent({ message, context: {
        intentRouting: true, railPreferencesEnabled: true, targetTrip,
        trips: [...trips].map(([number, entry]) => {
          const route = number === visibleTrip ? nodes : entry.route?.nodes;
          const draft = number === targetTrip ? known : entry.aiQueryDraft ?? entry.aiDraft;
          return { number, origin: describeAiNode(draft?.origin ?? route?.[0]),
            destination: describeAiNode(draft?.destination ?? route?.at(-1)) };
        }),
        firstDepartureWindow: known.window, sessionTransfer, sessionPreference,
        operation: known.operation, boundary: known.boundary,
        continueWhen: known.continueWhen, alternatives: known.alternatives,
        origin: describeAiNode(known.origin), destination: describeAiNode(known.destination),
        stops: known.stops.map((node) => ({ place: describeAiNode(node), stayDays: node.stayDays ?? 1 })),
        departureDate: known.departureDate, referenceDate: known.referenceDate,
        minimumTransferMinutes: known.minimumTransferMinutes, preference: known.preference,
        pendingStops: known.pendingStops.map(({ place, action, stayDays, position, relativeTo }) =>
          ({ place, action, stayDays, position, relativeTo })),
        pendingPlaces: known.unresolved, region: known.suggestion?.region,
      } }, signal));
      if (!current()) return;
      const intent = requireAiResponse(response);
      draft = routeAiIntent(intent);
    } else if (draft.boundary === "QUERY_ONLY") {
      aiQueryDraft = draft;
    } else {
      aiDraft = draft;
    }
    const result = draft && !draft.inputRequired && !draft.collectOnly ? await requestAiDraft(draft, turn) : null;
    if (!current()) return;
    if (result) settleAiRailResult(turn, draft, result);
    else if (draft?.collectOnly) {
      addAiMessage("assistant", `已记录第 ${draft.targetTrip} 趟的行程条件。需要查车时告诉我。`);
      turn.complete();
    } else if (draft) turn.needsInput();
    else turn.complete();
    if (turn.state.status === "cancelled") return;
    if (message && aiInput.value === inputValue) aiInput.value = "";
    lastUnanswered = undefined;
    syncAiInput();
  } catch (error) {
    if (turn.state.status !== "processing" || !current()) return;
    if (draft && error instanceof AiTurnError) {
      for (const control of aiLog.querySelectorAll("[data-ai-suggestion]")) control.remove();
      if (draft.boundary === "QUERY_ONLY") aiQueryDraft = draft;
      else aiDraft = draft;
    }
    turn.fail(error);
  }
}

function renderResults() {
  if (plan?.planVersion) results.dataset.planVersion = plan.planVersion;
  else delete results.dataset.planVersion;
  results.replaceChildren();
  if (!plan) return;
  for (let index = 0; index < nodes.length - 1; index++) {
    const leg = plan.legs[index];
    const section = el("section", { class: "replay-leg" },
      el("h2", { text: `${nodes[index].city.name} → ${nodes[index + 1].city.name}` }));
    results.append(section);
    if (!leg) {
      const message = index !== plan.failedLegIndex ? "等待前段匹配"
        : plan.emptyReason === "DATE_OUTSIDE_COVERAGE" ? "续程超出参考日期覆盖范围" : "未找到可行铁路区间";
      section.append(el("p", { class: "field-error", text: message }));
      continue;
    }
    if (index > 0) section.append(el("p", { class: "replay-connection", text: `停留 ${plan.nodes[index].stayDays} 天后续程` }));
    leg.trains.forEach((train, trainIndex) => {
      const { trip } = train;
      const key = trainKey(leg, trainIndex);
      if (trainIndex > 0) {
        const arrival = leg.trains[trainIndex - 1].trip.to;
        const connection = leg.connections?.[trainIndex - 1];
        const city = cities.get(train.fromCityId)?.name ?? "";
        const text = connection?.crossStation
          ? `${city}跨站换乘 · ${arrival.stopName} → ${trip.from.stopName} · 可用 ${minutes(connection.availableSeconds)} 分钟，接驳 ${minutes(connection.transferSeconds)} 分钟，额外缓冲 ${minutes(connection.bufferSeconds)} 分钟（${connection.source}）`
          : `${city}换乘 · ${trip.from.stopName}`;
        section.append(el("p", { class: "replay-connection", text }));
      }
      section.append(el("div", { class: "replay-train", attrs: { id: `train-${key}`, tabindex: "-1" } },
        el("strong", { text: trip.trainName }),
        el("p", { text: `${trip.from.stopName}（${trip.from.stopId}） ${clock(train.departureDateTime)} → ${trip.to.stopName}（${trip.to.stopId}） ${clock(train.arrivalDateTime)}` }),
        el("p", { class: "field-hint", dataset: { geometry: key } })));
    });
  }
  renderGeometryStatuses();
}

function renderMap() {
  const canvas = $("#map-canvas");
  if (plan?.planVersion) canvas.dataset.planVersion = plan.planVersion;
  else delete canvas.dataset.planVersion;
  if (!map) return;
  const markers = [];
  const lines = [];
  nodes.forEach((node, index) => {
    const first = index === 0;
    const last = index === nodes.length - 1;
    const arrival = plan?.legs[index - 1]?.trains.at(-1)?.toStation ?? stations.get(node.arrivalStopId);
    const departure = plan?.legs[index]?.trains[0]?.fromStation ?? stations.get(node.departureStopId);
    const station = first ? departure : last ? arrival : null;
    markers.push({
      kind: first ? "start" : last ? "end" : "waypoint",
      coord: coordinate(station ?? node.city),
      nodeId: node.id, cityName: node.city.name, stationName: station?.stopName, stopId: station?.stopId,
      pendingStation: !station, index: index + 1,
    });
    if (!first && !last) {
      for (const station of [arrival, departure?.stopId === arrival?.stopId ? null : departure]) {
        if (station) markers.push({ kind: "station", coord: coordinate(station), name: station.stopName,
          stopId: station.stopId, nodeId: node.id });
      }
    }
  });
  for (const leg of plan?.legs ?? []) {
    leg.trains.forEach((train, index) => {
      const key = trainKey(leg, index);
      const shape = geometry.get(key);
      if (shape?.status === "READY" && shape.points.length > 1) {
        lines.push({ key, candidateId: key, role: key === selectedTrain ? "selected" : "current", points: shape.points });
      }
      if (index > 0) {
        const previous = leg.trains[index - 1];
        const connection = leg.connections[index - 1];
        const transferStops = connection.crossStation ? [previous.toStation, train.fromStation] : [train.fromStation];
        for (const station of transferStops) {
          markers.push({ kind: "station", coord: coordinate(station), name: station.stopName, stopId: station.stopId, trainKey: key });
        }
      }
    });
  }
  const selected = new Set(nodes.map(({ city }) => city.cityId));
  const place = selectedPlace && { name: selectedPlace.place.name, coord: selectedPlace.coord };
  map.render({ markers, lines, gaps: [], catalogStations, place,
    cities: [...cities.values()].filter(({ cityId }) => !selected.has(cityId)) });
}

function mapPadding() {
  const rect = panel.getBoundingClientRect();
  return window.matchMedia("(max-width: 767px)").matches
    ? { top: rect.bottom + 16, left: 16, right: 48, bottom: 48 }
    : { left: rect.right + 24, top: 84, right: 80, bottom: 56 };
}

async function loadContext() {
  status.textContent = "正在读取历史数据…";
  const response = await api.loadContext();
  if (!response.ok) {
    status.textContent = errorText(response.error);
    status.append(" ", button("重试", loadContext));
    return;
  }
  context = response.data;
  const { version, coverageStart, coverageEnd } = context.dataset;
  $("#dataset-summary").textContent = `历史回放 · ${version}`;
  departure.value = reference.value = context.defaultReferenceServiceDate;
  reference.min = coverageStart;
  reference.max = coverageEnd;
  if (context.dataset.warnings?.length) {
    const details = $("#dataset-warnings");
    details.hidden = false;
    details.append(el("ul", {}, context.dataset.warnings.map((warning) => el("li", { text: warning }))));
  }
  status.textContent = "";
  recalculate();
  /* 城市目录就绪后再放开搜索：打开草稿依赖 cities，避免恢复时目录仍为空。 */
  try {
    await loadCities();
  } finally {
    search.disabled = false;
  }
}

async function loadCities() {
  const directory = await api.replayCities(context.dataset.version);
  const notice = $("#city-directory-status");
  if (!directory.ok) {
    notice.textContent = "地图城市加载失败。";
    notice.append(" ", button("重试加载城市", loadCities));
    return;
  }
  notice.replaceChildren();
  directory.data.items.sort((a, b) => b.stationCount - a.stationCount)
    .forEach((city) => cities.set(city.cityId, city));
  renderMap();
  await loadMapStations();
}

async function loadMapStations() {
  const notice = $("#city-directory-status");
  notice.replaceChildren();
  const directory = await api.replayStations(context.dataset.version);
  if (!directory.ok) {
    notice.textContent = "地图铁路站加载失败。";
    notice.append(" ", button("重试加载铁路站", loadMapStations));
    return;
  }
  catalogStations = directory.data.items;
  syncAiInput();
  renderMap();
}

toggle.addEventListener("click", () => setCollapsed(toggle.getAttribute("aria-expanded") === "true"));
const tabNames = ["route", "ai", "drafts"];
for (const name of tabNames) {
  const tab = $(`#${name}-tab`);
  tab.addEventListener("click", () => showTab(name));
  tab.addEventListener("keydown", (event) => {
    if (!["ArrowLeft", "ArrowRight", "Home", "End"].includes(event.key)) return;
    event.preventDefault();
    const index = tabNames.indexOf(name);
    const next = event.key === "Home" ? tabNames[0]
      : event.key === "End" ? tabNames.at(-1)
        : tabNames[(index + (event.key === "ArrowRight" ? 1 : -1) + tabNames.length) % tabNames.length];
    showTab(next, true);
  });
}
saveDraftButton.addEventListener("click", () => saveCurrentDraft());
aiInput.addEventListener("input", syncAiInput);
aiCancel.addEventListener("click", () => {
  if (aiTurn?.cancel()) aiInput.focus();
});
$("#ai-form").addEventListener("submit", (event) => {
  event.preventDefault();
  runAi(aiInput.value.trim());
});
for (const [input, field] of [[departure, "departureDate"], [reference, "referenceDate"], [transfer, "minimumTransferMinutes"]]) {
  input.addEventListener("input", () => {
    if (input === departure) departureEdited = true;
    if (input === transfer) {
      const value = transfer.validity.valid ? transfer.valueAsNumber : undefined;
      trips.get(visibleTrip).transfer = value;
      invalidateAi({ tripTransfer: value, minimumTransferMinutes: value ?? sessionTransfer,
        transferConflict: false }, { patchQuery: true });
    } else {
      invalidateAi({ [field]: currentAiDraft()[field] }, { patchQuery: true });
    }
  });
  input.addEventListener("change", () => recalculate());
}
search.addEventListener("input", (event) => { if (!composingSearch && !event.isComposing) queueSearch(); });
search.addEventListener("compositionstart", () => {
  composingSearch = true;
  clearSearchResults();
});
search.addEventListener("compositionend", () => {
  composingSearch = false;
  queueSearch();
});
placeSearch.addEventListener("click", findPlaces);
function dismissSearch() {
  search.value = "";
  clearSearchResults();
  search.focus();
}
$(".replay-search").addEventListener("keydown", (event) => {
  if (event.defaultPrevented || event.isComposing || composingSearch || selectedPlace?.composing) return;
  const inDetails = placeDetails.contains(event.target);
  if (event.key === "Escape") {
    event.preventDefault();
    if (inDetails) $("#place-details .icon-button").click();
    else dismissSearch();
    return;
  }
  if (event.key !== "ArrowDown" && event.key !== "ArrowUp") return;
  const input = inDetails ? selectedPlace.input : search;
  if (event.target !== input && !event.target.matches(".replay-match")) return;
  const selector = inDetails ? "#place-details .replay-match" : "#location-results .replay-match, #place-results .replay-match";
  const matches = [...document.querySelectorAll(selector)].filter((match) => !match.disabled);
  if (!matches.length) return;
  const current = matches.indexOf(event.target);
  const next = event.key === "ArrowDown" ? matches[current + 1] : matches[current === -1 ? matches.length - 1 : current - 1];
  event.preventDefault();
  (next ?? input).focus();
});

$(".map-tools").addEventListener("click", (event) => {
  const action = event.target.closest("button")?.dataset.mapAction;
  if (action === "fit") {
    if (nodes.length) map?.fit(mapPadding());
    else map?.fitCountry();
  }
  if (action === "zoom-in") map?.zoomIn();
  if (action === "zoom-out") map?.zoomOut();
});

const mapParams = new URLSearchParams(location.search);
function focusTrain(key) {
  selectedTrain = key;
  showTab("route");
  document.getElementById(`train-${key}`)?.focus();
  renderMap();
}

initMapController({
  container: $("#map-canvas"), sourceEl: $("#map-source"), noticeEl: $("#map-status"),
  config, forceMode: mapParams.get("map"), simulateFailure: { failNext: mapParams.get("mapfail") === "1" },
  callbacks: {
    onCityClick(cityId, keyboard) {
      addMapLocation(cities.get(cityId), null, keyboard);
    },
    onStationClick: chooseMapStation,
    onHotspotClick: pickHotspot,
    onMarkerClick: focusNode,
    onLineClick: focusTrain,
  },
}).then((controller) => {
  map = controller;
  renderMap();
  if (selectedPlace) map.locatePlace(mapPadding());
});
renderDrafts();
refreshDraftAvailability();
loadContext();
