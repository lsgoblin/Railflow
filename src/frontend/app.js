import { mountLive } from "./live.js";
/* 统一城市行程。新规划按北京时间自然日查车。 */
import { journeyCard, timeline } from "./atlas.js";
import { mountTerrain } from "./terrain.js?v=national1";
import config from "./config.js";
import { createApi, errorText } from "./api.js?v=stations1";
import { mountItineraries } from "./saved-itineraries.js";
import { gcj02ToWgs84, initMapController } from "./map.js?v=terrain1";
import { createAttractions } from "./attractions.js?v=20261220-map";
import { createPlaceInspector } from "./place-inspector.js";
import { mountFavorites } from "./favorites.js?v=20261220-map";
import { closeModal, el, ICONS, openModal } from "./ui.js";
import { mergeIntent, mergeManualStops, questions } from "./ai-itinerary.js";
import { AiTurnError, createAiTurn, requireAiResponse } from "./ai-turn.js";
import { createAiPlanApplication, matchesRailDispatch } from "./ai-plan-receipt.js";
import { diagnose } from "./ai-diagnosis.js";
import { changes } from "./ai-changes.js";
import { railNodes, travelSummary } from "./ai-travel.js";
import { requestAiRailTurn } from "./ai-rail-turn.js";
import { formatAiRailResult } from "./ai-rail-result.js";
import { mountAccount } from "./auth.js?v=20261220-map";
import { orderTrial } from "./rail-order.js";
import { renderRouteComparison } from "./route-comparison.js";

const $ = (selector) => document.querySelector(selector);
const api = createApi({ live: true });
const panel = $("#workspace-panel");
const itinerary = $("#itinerary");
const results = $("#replay-results");
const previewResults = $("#ai-preview-results");
const visibleResults = () => routePreview?.nodes ? previewResults : results;
const status = $("#query-status");
const search = $("#location-search");
const suggestions = $("#location-results");
const placeSearch = $("#place-search");
const placeStatus = $("#place-status");
const placeResults = $("#place-results");
const placeDetails = $("#place-details");
const departure = $("#departure-date");
const quickDays = [...document.querySelectorAll("#quick-days button")];
let serverTime, contextLoadedAt;
// Older servers only accept historical requests. Preserve their reference anchor.
const naturalDates = () => context?.dateMode === "NATURAL_DATE";
function currentDay(offset = 0) {
  if (!serverTime) return context?.today ?? context?.defaultReferenceServiceDate ?? "";
  return new Date(serverTime + performance.now() - contextLoadedAt + (8 + offset * 24) * 3600000)
    .toISOString().slice(0, 10);
}
function updateDays() {
  if (!context) return;
  const end = context.calendar?.planningEnd ?? context.dataset.coverageEnd;
  quickDays.forEach((button, i) => {
    const date = currentDay(i);
    button.disabled = !serverTime || date < context.dataset.coverageStart || date > end;
    button.setAttribute("aria-pressed", String(date === departure.value && !button.disabled));
    button.title = date;
  });
  const selected = departure.value;
  const reminder = naturalDates() && currentDay(14) >= context.calendar.reliableEnd
    ? `当前时刻表可规划至 ${end}，请及时更新数据。` : "";
  $("#calendar-note").textContent = !selected ? reminder
    : naturalDates() && (selected < departure.min || selected > departure.max) ? `可规划日期为 ${departure.min} 至 ${end}。`
    : context.calendar?.simulationEnabled && selected > context.calendar.reliableEnd
      ? `该日期可能含模拟推算，最晚可规划至 ${end}。实际开行以铁路公告为准。` : reminder;
}
quickDays.forEach((button, i) => button.addEventListener("click", () => {
  departure.value = currentDay(i);
  departure.dispatchEvent(new Event("input", { bubbles: true }));
  departure.dispatchEvent(new Event("change", { bubbles: true }));
}));
document.addEventListener("visibilitychange", () => { if (!document.hidden) updateDays(); });
const railStart = $("#rail-start");
const railEnd = $("#rail-end");
const railRank = $("#rail-rank");
const transfer = $("#transfer-minutes");
const routeMotionButton = $("#route-motion");
const toggle = $("#panel-toggle");
const aiInput = $("#ai-input");
const aiSend = $("#ai-send");
const aiCancel = $("#ai-cancel");
const aiStatus = $("#ai-status");
const aiRecovery = $("#ai-recovery");
const aiLog = $("#ai-log");
const nodes = [];
const stationLists = new Map();
const stations = new Map();
const cities = new Map();
let catalogStations = [];
let context;
let map;
let nextNodeId = 1;
let plan;
let comparisonGroup;
let routePreview;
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
let pendingTripRequest;
const trips = new Map([[1, {}]]);
let visibleTrip = 1;
let targetTrip = 1;
let sessionTransfer;
let sessionPreference;
let appliedSuggestion;
let routeVersion = 0;
let departureEdited = false;
let lastUnanswered;
let savedUi;
let editingPlan;
let stationFocus;
const stationIndex = new Map();
const attractions = createAttractions({
  api, popup: $("#stay-preview"), redraw: renderMap,
  favoriteButton: (item, cityId) => {
    if (!cityId) {
      const matches = [...cities.values()].filter(city => city.name.replace(/市$/, "") === item.city?.replace(/市$/, ""));
      if (matches.length === 1) cityId = matches[0].cityId;
    }
    return favorites.favoriteButton(item, cityId);
  },
  getRoute: () => ({ trip: visibleTrip, version: routeVersion, nodes, plan, entry: trips.get(visibleTrip) }),
  say: (text, extra) => addAiMessage("assistant", text, extra),
  busy: () => aiTurn?.state.status === "processing",
  run: (message, forced) => { showTab("ai"); runAi(message, undefined, forced); },
  fit: points => {
    if (window.matchMedia("(max-width: 767px)").matches) setCollapsed(true);
    map?.fit(mapPadding(), points);
  },
  goRoute: id => {
    if (routePreview) $("#edit-mode").click();
    showTab("route");
    const slot = [...document.querySelectorAll(`[data-stay="${id}"]`)].find(node => node.offsetHeight);
    if (slot) slot.scrollIntoView({ block: "nearest" });
    else focusNode(id);
  },
});
for (const [selector, icon] of [["#route-tab", ICONS.train], ["#ai-tab", ICONS.spark]]) {
  $(selector).insertAdjacentHTML("afterbegin", icon);
}

function mountStaySlots() {
  if (routePreview?.nodes) return;
  for (const slot of panel.querySelectorAll("[data-stay]")) slot.remove();
  if (routePreview) return;
  const cards = $("#route-editor").hidden ? results.querySelectorAll(".replay-leg") : [...itinerary.children].slice(1);
  nodes.slice(1).forEach((node, index) => cards[index]?.append(attractions.slot(node.id)));
  attractions.render();
}

function updateWorkspace() {
  const shown = routePreview?.candidate.plan ?? plan;
  $("#map-preview").hidden = !routePreview;
  const editing = !routePreview && (!plan || plan.emptyReason || editingPlan === plan);
  $("#route-editor").hidden = !editing;
  mountStaySlots();
  previewResults.hidden = !routePreview?.nodes;
  status.hidden = Boolean(routePreview?.nodes);
  results.hidden = Boolean(routePreview?.nodes || editing && plan && !plan.emptyReason);
  const mode = $("#edit-mode");
  mode.hidden = !routePreview && (!plan || Boolean(plan.emptyReason));
  mode.textContent = routePreview ? "退出预览" : editing ? "返回结果" : "编辑行程";
  $("#journey-card").replaceChildren(journeyCard({ nodes: routePreview?.nodes ?? nodes,
    plan: shown, date: departure.value, preview: Boolean(routePreview) }));
  updateDays();
  const dataset = trips.get(visibleTrip)?.saved?.dataset;
  const source = dataset && shown?.datasetVersion === dataset.version ? dataset : context?.dataset;
  $("#dataset-summary").textContent = [shown?.datasetVersion ?? source?.version, source?.attribution, source?.sourceUrl]
    .filter(Boolean).join(" · ") || "正在读取历史数据…";
}

$("#map-preview").addEventListener("click", () => {
  $("#edit-mode").click();
  $('[data-map-action="fit"]').focus();
});

$("#edit-mode").addEventListener("click", () => {
  if (routePreview) {
    if (routePreview.nodes) aiPreview = undefined;
    returnToRoute();
  } else {
    editingPlan = editingPlan === plan ? undefined : plan;
    updateWorkspace();
  }
  $("#route-panel").scrollTop = 0;
});

$("#prompts").addEventListener("click", event => {
  if (event.target.tagName !== "BUTTON") return;
  const available = aiInput.maxLength - aiInput.value.length + aiInput.selectionEnd - aiInput.selectionStart;
  if (available < event.target.textContent.length) {
    aiInput.focus();
    return;
  }
  aiInput.setRangeText(event.target.textContent, aiInput.selectionStart, aiInput.selectionEnd, "end");
  syncAiInput();
  aiInput.focus();
});

function selectStation(key, stopId, locate = true) {
  const station = stations.get(stopId) ?? stationIndex.get(stopId);
  stationFocus = { key, stopId, plan: routePreview?.candidate.plan ?? plan };
  focusTrain(key);
  const row = visibleResults().querySelector('.station-row[aria-pressed="true"]');
  if (row) {
    const details = row.closest("details");
    if (details) details.open = true;
    row.focus();
  }
  if (station && locate) map?.fit(mapPadding(), [coordinate(station)]);
}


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
  if (routePreview) return;
  editingPlan = plan;
  updateWorkspace();
  focusCard(document.getElementById(`visit-${nodeId}`), control);
}

function editNodes(previous, focusId, control) {
  edited();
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
  showTab("route");
  const previous = [...nodes];
  const node = { id: nextNodeId++, city, arrivalStopId: station?.stopId, departureStopId: station?.stopId };
  nodes.push(node);
  if (station) stations.set(station.stopId, station);
  editNodes(previous);
  if (!stationLists.has(city.cityId)) loadStations(city.cityId);
}

function mapFocusTarget() {
  if (panel.dataset.compact === "true") return toggle;
  return $("#route-panel").hidden ? $("#ai-tab") : search;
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

function loadMissingStations() {
  for (const { city } of nodes) {
    if (!stationLists.has(city.cityId)) loadStations(city.cityId);
  }
}

async function loadStations(cityId) {
  if (!context) return;
  const version = context.dataset.version;
  stationLists.set(cityId, { loading: true });
  renderNodes();
  const response = await api.replayCity(version, cityId);
  if (context.dataset.version !== version) return;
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
            if (!nodes.length) search.focus();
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
  mountStaySlots();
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
    datasetVersion: context?.dataset.version ?? plan?.datasetVersion, departureDate, referenceDate,
    minimumTransferMinutes: minimumTransferMinutes ?? context.defaultMinimumTransferMinutes,
    nodes: orderedNodes.map(({ city, arrivalStopId, departureStopId, stayDays }, index) => ({
      cityId: city.cityId, arrivalStopId, departureStopId,
      stayDays: index > 0 && index < orderedNodes.length - 1 ? stayDays : undefined,
    })),
  };
}

function applicableTransfer(tripTransfer) {
  // An explicitly cleared trip uses the default even when a session preference exists.
  return tripTransfer === undefined ? sessionTransfer : tripTransfer;
}

function syncTransferInput() {
  const trip = trips.get(visibleTrip);
  railStart.value = trip.window?.earliest ?? "";
  railEnd.value = trip.window?.latest ?? "";
  railRank.value = trip.rank ?? "";
  transfer.value = applicableTransfer(trips.get(visibleTrip).transfer) ?? "";
}

const segmentHistory = new WeakMap();

function rememberSegments(result, previous) {
  const old = segmentHistory.get(previous)?.current;
  const current = new Map();
  const before = result.legs.map((leg, index) => {
    const key = nodes[index].id + "/" + nodes[index + 1].id;
    current.set(key, leg);
    if (old) return old.get(key);
    const prior = previous?.legs[index];
    return prior?.fromCityId === leg.fromCityId && prior?.toCityId === leg.toCityId ? prior : undefined;
  });
  segmentHistory.set(result, { current, before });
}

function segmentSummary(leg) {
  return leg.trains.map(t => [t.trip.trainName, t.trip.from.stopName, t.trip.from.stopId, t.departureDateTime.slice(0, 19),
    t.trip.to.stopName, t.trip.to.stopId, t.arrivalDateTime.slice(0, 19)].join(" ")).join(" / ");
}

async function recalculate() {
  const previous = plan;
  const trip = trips.get(visibleTrip);
  trip.explanation = trip.intent = trip.matched = undefined;
  trip.stale = false;
  planRequest?.abort();
  clearRoutePreview();
  expireAiRoute(trip.routeAction);
  plan = undefined;
  comparisonGroup = undefined;
  geometry = new Map();
  selectedTrain = undefined;
  renderRoute();
  if (!context || nodes.length < 2) {
    if (context) status.textContent = nodes.length ? "再添加一个城市即可规划行程。" : "";
    return;
  }
  if (!departure.validity.valid || departure.value.length !== 10) {
    status.textContent = `请选择 ${departure.min} 至 ${departure.max} 内的出发日期。`;
    return;
  }
  if (!transfer.validity.valid) {
    status.textContent = "最短换乘间隔须为正整数分钟，也可以留空。";
    return;
  }
  if (itinerary.querySelector("input:invalid")) {
    status.textContent = "请为每个停留城市填写有效的停留天数。";
    return;
  }
  const request = new AbortController();
  planRequest = request;
  status.textContent = "正在计算行程…";
  const body = conditions();
  const key = conditionsKey();
  const response = await api.replayCandidates(body, request.signal, trip.rank);
  if (request.signal.aborted) return;
  if (!response.ok) {
    status.textContent = errorText(response.error);
    if (["DATASET_NOT_ACTIVE", "DATASET_NOT_FOUND"].includes(response.error.code)) {
      trip.stale = true;
      savedUi.render();
      return;
    }
    status.append(" ", button("重试", () => recalculate()));
    return;
  }
  const { candidates, ...primary } = response.data;
  if (candidates?.length) {
    comparisonGroup = { candidates, rankLabel: railRank.selectedOptions[0].textContent, selectedId: candidates[0].candidateId, checked: new Set() };
  }
  plan = comparisonGroup?.candidates[0].plan ?? primary;
  for (const item of comparisonGroup?.candidates ?? [{ plan }]) {
    rememberSegments(item.plan, previous?.datasetVersion === plan.datasetVersion ? previous : undefined);
  }
  trip.matched = key;
  status.textContent = plan.emptyReason ? "部分行程未匹配。" : "";
  renderRoute();
  await loadPlanGeometry(plan, request);
}

async function readPlanGeometry(selected, signal) {
  const requests = selected.legs.flatMap((leg) => leg.trains.map(async ({ trip, referenceServiceDate }, index) => {
    const entry = await api.loadGeometry({
      datasetVersion: selected.datasetVersion,
      tripId: trip.tripId, referenceServiceDate,
      fromStopId: trip.from.stopId, toStopId: trip.to.stopId,
      boardSequence: trip.boardSequence, alightSequence: trip.alightSequence,
    }, signal);
    return [trainKey(leg, index), entry.ok ? entry.data : { status: "ERROR", error: entry.error }];
  }));
  return new Map(await Promise.all(requests));
}

async function loadPlanGeometry(selected, request) {
  const shapes = await readPlanGeometry(selected, request.signal);
  if (request.signal.aborted || selected !== plan) return;
  geometry = shapes;
  renderGeometryStatuses();
  renderMap();
  if (!routePreview) map?.fit(mapPadding());
}

function renderRoute() {
  renderResults();
  renderMap();
}

function returnToRoute() {
  clearRoutePreview();
  renderRoute();
  if (nodes.length) map?.fit(mapPadding());
  else map?.fitCountry();
}

function clearRoutePreview() {
  routePreview?.request?.abort();
  routePreview = undefined;
}

function invalidateComparison() {
  edited();
  planRequest?.abort();
  if (!comparisonGroup) return;
  clearRoutePreview();
  comparisonGroup = undefined;
  renderRoute();
}

async function previewComparisonPlan(group, candidateId) {
  if (group !== comparisonGroup || candidateId === group.selectedId) return;
  const candidate = group.candidates.find((item) => item.candidateId === candidateId);
  if (!candidate) return;
  clearRoutePreview();
  group.open = true;
  const preview = routePreview = { candidate, request: new AbortController(), geometry: new Map() };
  refreshComparison("preview");
  renderMap();
  const shapes = await readPlanGeometry(candidate.plan, preview.request.signal);
  if (preview !== routePreview) return;
  preview.geometry = shapes;
  renderGeometryStatuses();
  renderMap();
}

function refreshComparison(key) {
  renderResults();
  results.querySelector(`[data-comparison-focus="${key}"]`)?.focus();
}

function adoptComparisonPlan(group, preview) {
  if (group !== comparisonGroup || preview !== routePreview) return;
  const { candidate, geometry: previewGeometry, selectedTrain: previewTrain } = preview;
  clearRoutePreview();
  invalidateAi();
  planRequest?.abort();
  group.selectedId = candidate.candidateId;
  group.comparing = false;
  const matched = trips.get(visibleTrip).matched;
  edited();
  plan = candidate.plan;
  trips.get(visibleTrip).matched = matched;
  geometry = previewGeometry;
  selectedTrain = previewTrain;
  refreshComparison(`use-${candidate.candidateId}`);
  renderMap();
  if (!geometry.size) {
    planRequest = new AbortController();
    void loadPlanGeometry(plan, planRequest);
  }
}

function trackLabel(shape) {
  switch (shape.sourceType) {
    case "GTFS_PROXY": return "原始轨迹（站位推算，未核验）";
    case "GTFS_OSM_PROXY": return "原始轨迹（OSM 站位，未核验）";
    case "GTFS_OSM_SECTION": return "局部铁路补段（推算未核验）";
    case "HISTORICAL_MATCH": return "历史匹配轨迹";
    case "HISTORICAL_PROXY": return "历史轨迹（站位推算）";
    case "INFERRED_UNVERIFIED": return "推算轨迹（未核验）";
    default: return shape.accuracy === "APPROXIMATE" ? "铁路轨迹（近似截取）" : "铁路轨迹可用";
  }
}

function renderGeometryStatuses() {
  const shapes = routePreview?.geometry ?? geometry;
  for (const label of visibleResults().querySelectorAll("[data-geometry]")) {
    const shape = shapes.get(label.dataset.geometry);
    const ready = shape?.status === "READY" && shape.points?.length > 1;
    const details = label.closest(".replay-train").querySelector(".train-details");
    const inferred = ["GTFS_PROXY", "GTFS_OSM_PROXY", "GTFS_OSM_SECTION", "HISTORICAL_PROXY",
      "INFERRED_UNVERIFIED"].includes(shape?.sourceType);
    if (ready && !inferred) details.append(label);
    else details.before(label);
    label.textContent = !shape ? "正在读取铁路轨迹…" : ready
      ? trackLabel(shape)
      : shape.status === "ERROR" ? `轨迹加载失败（${errorText(shape.error)}）`
        : `铁路轨迹缺失${geometryReasons[shape.reason] ? `（${geometryReasons[shape.reason]}）` : ""}`;
  }
}

function showTab(name, focus = false) {
  setCollapsed(false);
  for (const tab of [$("#route-tab"), $("#ai-tab")]) {
    const active = tab.id === `${name}-tab`;
    tab.setAttribute("aria-selected", String(active));
    tab.tabIndex = active ? 0 : -1;
    $(`#${tab.getAttribute("aria-controls")}`).hidden = !active;
    if (active && focus) tab.focus();
  }
  savedUi?.render();
}

function syncAiInput() {
  const processing = aiTurn?.state.status === "processing";
  aiSend.disabled = !catalogStations.length || processing || !aiInput.value.trim();
  aiCancel.hidden = !processing;
}

function renderAiTurn(state, retry) {
  savedUi?.render();
  const labels = {
    processing: state?.phase === "attraction" ? "正在核对停留景点…"
      : state?.phase === "rail" ? "正在匹配铁路行程…" : "AI 正在理解行程…",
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
    aiRecovery.append(button("重试", retry), button("手动编辑", () => {
      if (routePreview) $("#edit-mode").click();
      editingPlan = plan;
      showTab("route", true);
      updateWorkspace();
      $("#route-panel").scrollTop = 0;
    }));
  }
  syncAiInput();
  renderAiSummary();
}

function editAiNode(node, field) {
  invalidateComparison();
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
  live.clear();
  attractions.render();
  pendingTripRequest = undefined;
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
  return { nodes: [...nodes], plan, comparisonGroup, geometry, selectedTrain, appliedSuggestion, departureEdited,
    departureDate: departure.value, referenceDate: naturalDates() ? departure.value : plan?.referenceDate ?? currentDay(), status: status.textContent };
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
  clearRoutePreview();
  planRequest = undefined;
  clearSelectedPlace();
  trips.get(visibleTrip).route = visibleRoute();
  visibleTrip = number;
  const route = trips.get(number).route;
  nodes.splice(0, nodes.length, ...(route?.nodes ?? []));
  plan = route?.plan;
  comparisonGroup = route?.comparisonGroup;
  geometry = route?.geometry ?? new Map();
  selectedTrain = route?.selectedTrain;
  appliedSuggestion = route?.appliedSuggestion;
  departureEdited = route?.departureEdited ?? false;
  departure.value = route?.departureDate ?? currentDay();
  syncTransferInput();
  status.textContent = route?.status ?? "";
}

function currentAiDraft(newItinerary = false, number = visibleTrip) {
  const trip = trips.get(number);
  const route = number === visibleTrip ? visibleRoute() : trip.route;
  const travel = newItinerary ? undefined : trip.travel;
  const path = newItinerary ? [] : route?.nodes ?? [];
  const ordered = travel?.roundTrip && path.length >= 3 && path[0].city.cityId === path.at(-1).city.cityId
    ? path.slice(0, -1) : path;
  const chosenDate = !newItinerary && (route?.departureEdited || ordered.length > 1) ? route.departureDate : null;
  const destination = ordered.length > 1 ? ordered.at(-1) : null;
  return {
    travel, lastStop: newItinerary ? undefined : trip.lastStop,
    origin: ordered[0], destination, stops: ordered.slice(1, -1), targetTrip: number,
    pendingStops: [], unresolved: {},
    departureDate: chosenDate, referenceDate: naturalDates() ? chosenDate : route?.referenceDate ?? context?.defaultReferenceServiceDate,
    tripTransfer: trip.transfer, window: trip.window, tripPreference: trip.preference,
    minimumTransferMinutes: applicableTransfer(trip.transfer),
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
    `${node.suggested ? "建议" : ""}${describeAiNode(node)}停留 ${node.stayDays ?? 1} 天`), describeAiNode(draft.destination)].filter(Boolean).join(" → ");
  const labels = [trips.size > 1 && `第 ${targetTrip} 趟`, route, draft.departureDate && `出发 ${draft.departureDate}`,
    draft.minimumTransferMinutes && `最短换乘 ${draft.minimumTransferMinutes} 分钟`,
    draft.window?.earliest && `首班不早于 ${draft.window.earliest}`,
    draft.window?.latest && `首班不晚于 ${draft.window.latest}`,
    draft.travel?.lastPreference && `末段偏好 ${draft.travel.lastPreference}`,
    draft.travel?.totalDays && `共 ${draft.travel.totalDays} 天（含交通）`,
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
  const preview = aiPreview?.previewVersion === routeVersion && aiPreview.targetTrip === number ? aiPreview : null;
  const plan = preview?.previewPlan ?? route?.plan;
  const geometry = preview ? preview.previewGeometry : route?.geometry;
  const trains = plan?.legs.flatMap((leg) => leg.trains.map((train, index) => {
    const { trip, departureDateTime, arrivalDateTime } = train;
    const shape = geometry.get(trainKey(leg, index));
    const track = !shape ? "轨迹仍在读取" : shape.status === "ERROR" ? "轨迹读取失败"
      : shape.status === "READY" && shape.points?.length > 1
        ? trackLabel(shape)
        : geometryReasons[shape.reason] ?? "轨迹缺失";
    return `${trip.trainName}${trip.calendarSource?.startsWith("SIMULATED_") ? "（模拟推算）" : ""}：${clock(departureDateTime)} ${trip.from.stopName} → ${clock(arrivalDateTime)} ${trip.to.stopName}（${track}）`;
  }));
  if (!trains?.length) return "当前行程没有已匹配的铁路区间可供解释。";
  return [
    `时刻表版本 ${plan.datasetVersion}。`,
    plan.emptyReason && "部分区间未匹配，以下为已匹配区间。",
    ...trains,
    preview ? preview.recommendation : trips.get(number).proofPlan === plan ? trips.get(number).proof : null,
    ...diagnose(plan, cityNameFor),
  ].filter(Boolean).join("\n");
}

const tripQuestion = "请确认要处理哪一趟行程，可用趟次或起终点指明。";

function dialogueReply(data) {
  if (typeof data.reply !== "string" || !data.reply.trim()) {
    throw new AiTurnError("service_error", "AI 未返回有效回复，请重试。");
  }
  return data.reply.trim();
}

function resolveTripAnswer(intent) {
  if (!intent.resumeTrip) return intent;
  const original = pendingTripRequest?.intent;
  const number = intent.railPreferences?.targetTrip;
  if (!original || !trips.has(number) || original.operation !== intent.operation || original.boundary !== intent.boundary) {
    throw new AiTurnError("service_error", "无法确认原请求对应的行程，请重试或说明具体要求。");
  }
  return { ...original, railPreferences: { ...original.railPreferences, targetTrip: number } };
}

function routeAiIntent(intent) {
  const rules = intent.railPreferences ?? {};
  switch (intent.operation) {
    case "GREETING":
    case "OUT_OF_SCOPE":
    case "ATTRACTIONS":
      if (intent.attraction) return;
      addAiMessage("assistant", dialogueReply(intent));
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
    return { inputRequired: true };
  }
  pendingTripRequest = undefined;
  if (newTrip) trips.set(next, {});
  selectAiTarget(newTrip ? next : requested);
  if (intent.travel?.cancelPreview) {
    aiPreview = aiQueryDraft = undefined;
    if (routePreview?.nodes) {
      clearRoutePreview();
      renderRoute();
    }
    addAiMessage("assistant", "已取消预览，原行程保留。");
    return;
  }
  if (intent.operation === "EXPLAIN") {
    addAiMessage("assistant", explainAiPlan(targetTrip));
    return;
  }

  // A condition delta on a travel preview cannot by itself authorize adoption.
  if (aiQueryDraft?.travel?.explore && intent.operation === "MODIFY" &&
      (intent.stops.length || intent.travel || intent.preference != null || intent.departureDate)) {
    intent = { ...intent, operation: "QUERY", boundary: "QUERY_ONLY" };
  }
  const queryOnly = intent.operation === "QUERY" || intent.operation === "COMPARE";
  if (intent.boundary !== (queryOnly ? "QUERY_ONLY" : "ITINERARY_CHANGE")) {
    throw new AiTurnError("service_error", "AI 未返回与回合类型一致的操作范围，请重试。");
  }
  if (!queryOnly && (aiQueryDraft || intent.operation === "MODIFY") && !Object.entries(rules).some(([key, value]) => key !== "targetTrip" && value) &&
      !intent.travel && !isConditionalAiDraft(intent) && !intent.stops.length && [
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
  const previous = queryOnly ? aiQueryDraft ?? aiDraft : creating && aiDraft?.operation !== "CREATE" ? undefined : aiDraft;
  const draft = mergeIntent(previous ?? currentAiDraft(creating, targetTrip), intent, resolveAiPlace, naturalDates());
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
    delete draft[field];
    if (intent.boundary === "QUERY_ONLY") return;
    delete trip[key];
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
      if (trips.get(visibleTrip).transfer === undefined) syncTransferInput();
    } else {
      if (rules.clearTransfer) {
        draft.tripTransfer = null;
        if (intent.boundary === "ITINERARY_CHANGE") {
          trip.transfer = null;
          if (aiDraft) aiDraft.tripTransfer = null;
          if (targetTrip === visibleTrip) syncTransferInput();
        }
      }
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
  draft.minimumTransferMinutes = applicableTransfer(draft.tripTransfer);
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

async function askAiQuestion(turn, question, message, draft, acknowledgment) {
  const response = await turn.call("question", (signal) => api.aiQuestion({
    question, message, acknowledgment,
    origin: describeAiNode(draft?.origin), destination: describeAiNode(draft?.destination),
    departureDate: draft?.departureDate, targetTrip: draft?.targetTrip,
  }, signal));
  turn.assertActive();
  return dialogueReply(requireAiResponse(response));
}

function draftRequirements(draft) {
  const { coverageStart, coverageEnd } = context.dataset;
  const missing = questions(draft, coverageStart, context.calendar?.planningEnd ?? coverageEnd);
  if (draft.windowConflict || (draft.window?.earliest && draft.window.latest && draft.window.earliest > draft.window.latest)) {
    missing.push("首班车时段有冲突或跨午夜。请确认实际出发日期，以及该日的北京时间范围。");
  }
  if (draft.transferConflict) missing.push("请确认一个最短换乘间隔（正整数分钟）。");
  const alternatives = resolveRailAlternatives(draft, missing);
  return { question: missing[0], alternatives };
}

async function requestAiDraft(draft, turn, message, acknowledgment) {
  const { coverageStart } = context.dataset;
  const coverageEnd = context.calendar?.planningEnd ?? context.dataset.coverageEnd;
  if (draft.referenceDate && (draft.referenceDate < coverageStart || draft.referenceDate > coverageEnd)) {
    throw new AiTurnError("date_outside_coverage", `出发日超出数据范围。请选择 ${coverageStart} 至 ${coverageEnd} 内的日期。`);
  }
  const { question, alternatives } = draftRequirements(draft);
  const query = draft.boundary === "QUERY_ONLY";
  const suggested = draft.suggestion?.node;
  const suggestionText = suggested ? `建议以${suggested.city.name}为目的城市，可更换。` : "";
  for (const control of aiLog.querySelectorAll("[data-ai-suggestion]")) control.remove();
  draft.awaitingAnswer = Boolean(question);
  if (question) {
    const reply = await askAiQuestion(turn, question, message, draft, acknowledgment);
    turn.assertActive();
    const choose = suggested && !draft.suggestion.applied && button(`采用${suggested.city.name}`, () => {
      if ((aiQueryDraft ?? aiDraft) !== draft || aiTurn?.state.status === "processing") return;
      runAi(null, { ...draft, destination: suggested, suggestion: { ...draft.suggestion, applied: true } });
    }, { "data-ai-suggestion": "" });
    if (query) aiQueryDraft = draft;
    else aiDraft = draft;
    addAiMessage("assistant", [acknowledgment, suggestionText, reply].filter(Boolean).join("\n"), choose);
    return null;
  }

  if (acknowledgment) addAiMessage("assistant", acknowledgment);
  const ordered = railNodes(draft);
  const primary = planBody(ordered, draft.departureDate, draft.referenceDate, draft.minimumTransferMinutes);
  if (draft.window) primary.firstDepartureWindow = draft.window;
  draft.dispatch = { operation: draft.operation, boundary: draft.boundary, primary,
    continueWhen: draft.continueWhen, alternatives, targetTrip: draft.targetTrip,
    candidateId: draft.previewCandidateId, totalDays: draft.travel?.totalDays,
    preference: [draft.travel?.lastPreference && `仅最后一段：${draft.travel.lastPreference}`, draft.preference]
      .filter(Boolean).join("；").slice(0, 120) || undefined };
  return requestAiRailTurn(api, turn, draft.dispatch);
}

const cityNameFor = (id) => cities.get(id)?.name;
const invalidRailReceipt = () => new AiTurnError("invalid_receipt", formatAiRailResult({ reason: "invalid_receipt" }, cityNameFor));

function draftFromRailRequest(draft, request) {
  const previous = railNodes(draft);
  const ordered = request.nodes.map(({ cityId, arrivalStopId, departureStopId, stayDays }, index) => {
    const city = cities.get(cityId);
    if (!city) throw invalidRailReceipt();
    return { id: previous[index]?.city.cityId === cityId ? previous[index].id : undefined,
      suggested: previous[index]?.suggested, city, arrivalStopId: arrivalStopId ?? undefined, departureStopId: departureStopId ?? undefined,
      stayDays: stayDays ?? undefined };
  });
  const { departureDate, referenceDate, minimumTransferMinutes } = request;
  if (draft.travel?.roundTrip) ordered.pop();
  const destination = ordered.at(-1);
  const suggestion = draft.suggestion?.node?.city.cityId === destination.city.cityId ? draft.suggestion : undefined;
  return { ...draft, origin: ordered[0], stops: ordered.slice(1, -1), destination, suggestion,
    departureDate, referenceDate, minimumTransferMinutes };
}

function applyAiDraft(candidate, { draft, request, receipt }) {
  const { planVersion } = candidate;
  const selected = draftFromRailRequest(draft, request);
  const ordered = railNodes(selected);
  const number = draft.targetTrip;
  const text = formatAiRailResult({ receipt, reason: "goal_reached", applied: true,
    recommendation: draft.recommendation }, cityNameFor);
  const trip = trips.get(number);

  selectVisibleTrip(number);
  planRequest?.abort();
  clearRoutePreview();
  planRequest = undefined;
  nodes.splice(0, nodes.length, ...ordered.map((node) => node.id ? node : { ...node, id: nextNodeId++ }));
  Object.assign(trip, { travel: selected.travel, lastStop: selected.lastStop, preference: selected.tripPreference, transfer: selected.tripTransfer,
    window: selected.window });
  appliedSuggestion = selected.suggestion && { ...selected.suggestion, node: nodes.at(-1) };
  aiDraft = undefined;
  aiQueryDraft = undefined;
  aiPreview = undefined;
  departureEdited = true;
  departure.value = selected.departureDate;

  syncTransferInput();
  plan = { ...candidate.plan, planVersion };
  edited();
  trip.stale = false;
  trip.proofPlan = plan;
  trip.proof = draft.recommendation;
  trip.explanation = text;
  trip.intent = draft.operation === "MODIFY" ? "调整行程" : "规划行程";
  trip.matched = conditionsKey();
  comparisonGroup = undefined;
  geometry = candidate.geometry;
  selectedTrain = undefined;
  status.textContent = "";
  routeVersion++;
  live.clear();
  clearAiPlanActions();
  renderNodes();
  renderRoute();
  map?.fit(mapPadding());
  loadMissingStations();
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
      renderRoute();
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
    if (draft.previewSegments && (draft.previewCandidateId !== result.candidateId || JSON.stringify(segmentIds) !== JSON.stringify(draft.previewSegments) ||
        JSON.stringify(receipt.plan) !== JSON.stringify(draft.previewPlan))) {
      throw new AiTurnError("invalid_receipt", "这次核对的车次与原候选不同，请重新查询后再确认。");
    }
    if (!receipt?.plan?.legs?.length) throw invalidRailReceipt();
    const summary = travelSummary(draft, receipt.plan);
    if (summary.error) {
      addAiMessage("assistant", summary.error);
      return () => turn.needsInput();
    }
    const before = targetTrip === visibleTrip ? plan : trips.get(targetTrip).route?.plan;
    const difference = action === "PREVIEW" ? changes(before, receipt.plan, cityNameFor) : "";
    const proof = draft.previewProof ?? recommendation;
    draft.recommendation = [summary.text, proof, difference].filter(Boolean).join("\n");
    const accepted = acceptAiPlan({ turn, receipt, authorization, request, draft });
    if (accepted.status === "ignored") throw invalidRailReceipt();
    if (accepted.status === "preview") {
      aiPreview = { ...draftFromRailRequest(draft, request), previewProof: proof, previewCandidateId: result.candidateId, previewGeometry: accepted.candidate.geometry, previewPlan: receipt.plan, previewSegments: segmentIds, previewVersion: routeVersion };
      clearRoutePreview();
      routePreview = { candidate: accepted.candidate, geometry: accepted.candidate.geometry,
        nodes: railNodes(aiPreview), referenceDate: aiPreview.referenceDate };
      renderRoute();
      map?.fit(mapPadding());
      const text = formatAiRailResult({ receipt, reason, recommendation: draft.recommendation }, cityNameFor);
      const reply = addAiMessage("assistant", trips.size > 1 ? `第 ${targetTrip} 趟\n${text}` : text);
      reply.dataset.planVersion = accepted.candidate.planVersion;
    }
    return () => turn.complete();
  }

  if (action === "END" && (reason === "user_cancelled" || reason === "route_changed")) {
    turn.cancel(reason);
    return;
  }
  const needsInput = action === "ASK";
  if (!needsInput && action !== "EXPLAIN" && action !== "END") throw invalidRailReceipt();
  const details = reason === "duration_exceeded" && receipt?.plan
    ? travelSummary(draft, receipt.plan).error
    : formatAiRailResult({ receipt, reason, needsInput, natural: naturalDates(), conditions: draft.dispatch.primary }, cityNameFor);
  if (!details) throw invalidRailReceipt();
  const message = trips.size > 1 ? `第 ${targetTrip} 趟\n${details}` : details;
  if (needsInput) {
    addAiMessage("assistant", message);
    return () => turn.needsInput(reason);
  } else {
    // Keep the railway failure as the terminal state after independent city exploration.
    return () => { throw new AiTurnError(reason, message); };
  }
}

async function runAi(message, acceptedDraft, forced) {
  if (aiTurn?.state.status === "processing" || !catalogStations.length || (!message && !acceptedDraft)) return;
  if (routePreview?.nodes) returnToRoute();
  const inputValue = aiInput.value;
  let draft = acceptedDraft;
  let command = forced?.command;
  const before = attractions.generation;
  let attractionTrip = forced?.s.trip;
  let acknowledgment;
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
    await accountUi.refresh();
    if (!current()) return;
    if (!draft && !forced) {
      const known = aiQueryDraft ?? aiDraft ?? currentAiDraft(false, targetTrip);
      const task = pendingTripRequest?.intent ?? known;
      const response = await turn.call("intent", (signal) => api.aiIntent({ message, context: {
        intentRouting: true, railPreferencesEnabled: true, naturalDialogue: true, targetTrip,
        attraction: attractions.context(targetTrip),
        pendingQuestion: pendingTripRequest ? tripQuestion : known.awaitingAnswer ? draftRequirements(known).question : undefined,
        pendingTripRequest: pendingTripRequest?.message,
        trips: [...trips].map(([number, entry]) => {
          const route = number === visibleTrip ? nodes : entry.route?.nodes;
          const draft = number === targetTrip ? known : entry.aiQueryDraft ?? entry.aiDraft;
          return { number, origin: describeAiNode(draft?.origin ?? route?.[0]),
            destination: describeAiNode(draft?.destination ?? route?.at(-1)) };
        }),
        hasPreview: Boolean(aiPreview && aiPreview.previewVersion === routeVersion), lastStop: known.lastStop, travel: known.travel, firstDepartureWindow: known.window, sessionTransfer, sessionPreference,
        operation: task.operation, boundary: task.boundary,
        continueWhen: task.continueWhen, alternatives: task.alternatives,
        origin: describeAiNode(known.origin), destination: describeAiNode(known.destination),
        stops: known.stops.map((node) => ({ place: describeAiNode(node), suggested: node.suggested, stayDays: node.stayDays ?? 1 })),
        departureDate: known.departureDate, referenceDate: known.referenceDate,
        minimumTransferMinutes: known.minimumTransferMinutes, preference: known.preference,
        pendingStops: known.pendingStops.map(({ place, action, stayDays, position, relativeTo }) =>
          ({ place, action, stayDays, position, relativeTo })),
        pendingPlaces: known.unresolved, region: known.suggestion?.region,
      } }, signal));
      if (!current()) return;
      const intent = resolveTripAnswer(requireAiResponse(response));
      command = intent.attraction;
      attractionTrip = intent.railPreferences?.targetTrip;
      draft = routeAiIntent(intent);
      if (draft?.inputRequired) {
        const question = await askAiQuestion(turn, tripQuestion, message);
        if (!current()) return;
        pendingTripRequest = { message, intent };
        addAiMessage("assistant", question);
      } else if (draft) {
        acknowledgment = intent.reply;
      }
    } else if (draft?.boundary === "QUERY_ONLY") {
      aiQueryDraft = draft;
    } else if (draft) {
      aiDraft = draft;
    }
    const result = draft && !draft.inputRequired && !draft.collectOnly
      ? await requestAiDraft(draft, turn, message, acknowledgment) : null;
    if (!current()) return;
    let finish = () => turn.complete();
    if (result) finish = settleAiRailResult(turn, draft, result);
    else if (draft?.collectOnly) {
      addAiMessage("assistant", acknowledgment || `已记录第 ${draft.targetTrip} 趟的行程条件。需要查车时告诉我。`);
    } else if (draft) finish = () => turn.needsInput();
    const browsingDraft = Boolean(draft && result?.action !== "APPLY");
    if (command && !draft?.inputRequired && turn.isActive() &&
      (!browsingDraft || ["SEARCH", "NEARBY"].includes(command.action))) {
      await attractions.handle(turn, command, message, {
        trip: draft?.targetTrip ?? attractionTrip ?? targetTrip, draft, forced, before, browsingDraft,
      });
      aiLog.scrollTop = aiLog.scrollHeight;
    }
    finish?.();
    if (turn.state.status === "cancelled") return;
    if (message && aiInput.value === inputValue) aiInput.value = "";
    lastUnanswered = undefined;
    syncAiInput();
  } catch (error) {
    if (turn.state.status !== "processing" || !current()) return;
    if (draft && !draft.inputRequired && error instanceof AiTurnError) {
      for (const control of aiLog.querySelectorAll("[data-ai-suggestion]")) control.remove();
      if (draft.boundary === "QUERY_ONLY") aiQueryDraft = draft;
      else aiDraft = draft;
    }
    turn.fail(error);
  }
}

function renderResults() {
  const displayNodes = routePreview?.nodes ?? nodes;
  if (editingPlan !== plan) editingPlan = undefined;
  if (stationFocus?.plan !== (routePreview?.candidate.plan ?? plan)) stationFocus = undefined;
  updateWorkspace();
  savedUi?.render();
  if (plan?.planVersion) results.dataset.planVersion = plan.planVersion;
  else delete results.dataset.planVersion;
  previewResults.replaceChildren();
  const container = visibleResults();
  if (container === results) results.replaceChildren();
  if (!plan && !routePreview) return;
  const group = routePreview?.nodes ? null : comparisonGroup;
  const preview = routePreview;
  const shownPlan = preview?.candidate.plan ?? plan;
  const selected = group?.candidates.find(c => c.plan === shownPlan);
  if (selected?.metrics && trips.get(visibleTrip).rank === "GDC") {
    const m = selected.metrics;
    container.append(el("p", { class: "replay-connection",
      text: "G/D/C 前缀 " + m.matched + "/" + m.trains + (m.matched < m.trains ? " · 部分匹配" : "") }));
  }
  if (group?.candidates.length > 1) {
    const choices = el("details", { class: "route-choices", attrs: { open: Boolean(preview || group.comparing || group.open) },
      on: { toggle: () => { if (choices.isConnected && !preview && !group.comparing) group.open = choices.open; } } },
      el("summary", { text: preview ? "预览方案" : `切换或比较方案（${group.candidates.length}）` }));
    results.append(choices);
    choices.append(renderRouteComparison(group, {
      previewId: preview?.candidate.candidateId,
      view: (id) => previewComparisonPlan(group, id),
      adopt: () => adoptComparisonPlan(group, preview),
      back: () => {
        if (preview !== routePreview) return;
        clearRoutePreview();
        const prefix = group.comparing ? "view-compared-" : "use-";
        refreshComparison(`${prefix}${preview.candidate.candidateId}`);
        renderMap();
      },
      refresh: (key) => {
        if (group === comparisonGroup) refreshComparison(key);
      },
    }));
    if (group.comparing && !preview) return;
  }
  if (!preview && selected?.metrics && trips.get(visibleTrip).matched === conditionsKey()) {
    const rank = trips.get(visibleTrip).rank;
    const trial = orderTrial(selected, nodes.map(n => n.city.name), conditions(),
      (body, signal) => api.replayCandidates(body, signal, rank));
    if (trial) container.append(trial);
  }
  for (let index = 0; index < displayNodes.length - 1; index++) {
    const leg = shownPlan.legs[index];
    const direct = displayNodes.length === 2 && leg?.trains.length === 1 && !shownPlan.emptyReason;
    const section = el("section", { class: "replay-leg" },
      el("h2", { class: direct ? "visually-hidden" : "", text: `${displayNodes[index].city.name} → ${displayNodes[index + 1].city.name}` }));
    container.append(section);
    if (!leg) {
      const message = index !== shownPlan.failedLegIndex ? "等待前段匹配"
        : shownPlan.emptyReason === "DATE_OUTSIDE_COVERAGE" ? "续程超出可规划日期范围"
        : shownPlan.departureDate > context?.calendar?.reliableEnd ? "该日期没有可用方案，部分列车缺少推算依据。" : "未找到可行铁路区间";
      section.append(el("p", { class: "field-error", text: message }));
      continue;
    }
    const before = segmentHistory.get(shownPlan)?.before[index];
    if (before && segmentSummary(before) !== segmentSummary(leg)) {
      section.append(el("details", { class: "replay-connection" },
        el("summary", { text: "本段已调整 · 查看原安排" }),
        el("p", { text: segmentSummary(before) })));
    }
    if (index > 0) section.append(el("p", { class: "replay-connection", text: `停留 ${shownPlan.nodes[index].stayDays} 天后续程` }));
    leg.trains.forEach((train, trainIndex) => {
      const { trip } = train;
      const key = trainKey(leg, trainIndex);
      if (trainIndex > 0) {
        const arrival = leg.trains[trainIndex - 1].trip.to;
        const connection = leg.connections?.[trainIndex - 1];
        const city = cities.get(train.fromCityId)?.name ?? "";
        const text = connection?.crossStation
          ? `${city}跨站换乘 · ${arrival.stopName} → ${trip.from.stopName} · 可用 ${minutes(connection.availableSeconds)} 分钟，接驳 ${minutes(connection.transferSeconds)} 分钟，额外缓冲 ${minutes(connection.bufferSeconds)} 分钟（${connection.source}）`
          : `${city}换乘 · ${trip.from.stopName} · 可用 ${minutes(connection.availableSeconds)} 分钟，最短间隔 ${minutes(connection.bufferSeconds)} 分钟`;
        const margin = connection.availableSeconds - connection.transferSeconds - connection.bufferSeconds;
        const start = leg.trains[trainIndex - 1].arrivalDateTime.slice(0, 19).replace("T", " ");
        const end = train.departureDateTime.slice(0, 19).replace("T", " ");
        section.append(el("p", { class: "replay-connection",
          text: text + " · 余量 " + margin + " 秒 · " + start + " → " + end }));
      }
      section.append(el("div", { class: "replay-train", dataset: { trainKey: key }, attrs: { id: `${preview?.nodes ? "preview-" : ""}train-${key}`, tabindex: "-1" } },
        el("strong", { class: direct ? "visually-hidden" : "", text: trip.trainName }),
        ...(trip.calendarSource?.startsWith("SIMULATED_") ? [el("span", { class: "calendar-simulation",
          text: trip.calendarSource === "SIMULATED_B" ? "模拟推算 · 近期规律" : "模拟推算" })] : []),
        timeline(train, shownPlan.datasetVersion, shownPlan.legs[0].trains[0].departureDateTime, api,
          stopId => selectStation(key, stopId), renderMap),
        el("p", { class: "field-hint", dataset: { geometry: key } }),
        el("details", { class: "field-hint train-details" },
          el("summary", { text: "车次详情" }),
          el("p", { text: `${shownPlan.dateOffsetDays ? "参考服务日" : "始发日"} ${train.referenceServiceDate}` }),
          el("p", { text: `原始发车 ${trip.from.departureTime ?? "未知"}，原始到达 ${trip.to.arrivalTime ?? "未知"}。历史票价未知。` }))));
    });
  }
  mountStaySlots();
  renderGeometryStatuses();
}

function liveInput() {
  return { ...planBody(nodes, departure.value, null, transfer.value ? Number(transfer.value) : (context?.defaultMinimumTransferMinutes ?? 30)),
    rank: railRank.value, travelDate: departure.value, earliest: $("#rail-start").value || null, latest: $("#rail-end").value || null,
    seatType: $("#live-seat").value || null, availableOnly: $("#live-stock").checked };
}
const live = mountLive(liveInput, () => [visibleTrip, routeVersion], renderMap,
  () => serverTime ? serverTime + performance.now() - contextLoadedAt : Date.now(),
  (id,result,body) => {
    const trip = trips.get(visibleTrip);
    trip.liveChoice = { id, body, segments: result.trains.map(({trainCode,from,to,departureAt,arrivalAt}) =>
      ({trainCode,from,to,departureAt,arrivalAt})) };
    edited();
  }, () => { invalidateComparison(); invalidateAi(); live.refresh(); });

function currentRoutes() {
  if (live.view()) return live.view();
  const active = routePreview?.candidate.plan ?? plan;
  const shapes = routePreview?.geometry ?? geometry;
  const focus = routePreview ? routePreview.selectedTrain : selectedTrain;
  const lines = [];
  let missing = 0;
  for (const leg of active?.legs ?? []) {
    leg.trains.forEach((train, index) => {
      const key = trainKey(leg, index);
      const shape = shapes.get(key);
      if (shape?.status === "READY" && shape.points.length > 1) {
        lines.push({ key, candidateId: key, role: key === focus ? "selected" : "current", points: shape.points, source: shape.source });
      } else missing++;
    });
  }
  return { lines, missing, plan: active };
}

function renderMap() {
  live.check();
  refreshTerrain();
  const displayNodes = routePreview?.nodes ?? nodes;
  const canvas = $("#map-canvas");
  if (plan?.planVersion) canvas.dataset.planVersion = plan.planVersion;
  else delete canvas.dataset.planVersion;
  if (comparisonGroup) canvas.dataset.candidateId = comparisonGroup.selectedId;
  else delete canvas.dataset.candidateId;
  if (routePreview) canvas.dataset.previewCandidateId = routePreview.candidate.candidateId ?? routePreview.candidate.planVersion;
  else delete canvas.dataset.previewCandidateId;
  if (!map) return;
  const dynamic = live.view();
  const shownPlan = dynamic ? null : routePreview?.candidate.plan ?? plan;
  const markers = [];
  const { lines } = currentRoutes();
  displayNodes.forEach((node, index) => {
    const first = index === 0;
    const last = index === displayNodes.length - 1;
    const arrival = shownPlan?.legs[index - 1]?.trains.at(-1)?.toStation ?? stations.get(node.arrivalStopId);
    const departure = shownPlan?.legs[index]?.trains[0]?.fromStation ?? stations.get(node.departureStopId);
    const endpoints = [dynamic?.train?.fromCode, dynamic?.train?.toCode];
    const point = endpoints.map(code => stationIndex.get(code)).find(s =>
      s && catalogStations.some(entry => entry.cityId === node.city.cityId && entry.station.stopId === s.stopId));
    const station = point ?? (first ? departure : last ? arrival : null);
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
  if (dynamic?.train) {
    for (const code of new Set(dynamic.trains.flatMap(t => [t.fromCode,t.toCode]))) {
      const station = stationIndex.get(code);
      if (station && !markers.some(m => m.stopId === code))
        markers.push({ kind: "station", coord: coordinate(station), name: station.stopName, stopId: code });
    }
  }
  for (const leg of shownPlan?.legs ?? []) {
    leg.trains.forEach((train, index) => {
      const key = trainKey(leg, index);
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
  for (const row of dynamic ? [] : visibleResults().querySelectorAll(".station-row")) {
    const stopId = row.dataset.stop;
    const key = row.closest(".replay-train").dataset.trainKey;
    const active = stationFocus && stationFocus.plan === shownPlan && stationFocus.key === key && stationFocus.stopId === stopId;
    row.setAttribute("aria-pressed", String(Boolean(active)));
    if (!active && row.closest("details:not([open])")) continue;
    let marker = markers.find(m => m.stopId === stopId);
    const station = stations.get(stopId) ?? stationIndex.get(stopId);
    if (!marker && station) {
      marker = { kind: "station", coord: coordinate(station), name: station.stopName, stopId };
      markers.push(marker);
    }
    if (marker && (!marker.timelineKey || active)) {
      marker.timelineKey = key;
      marker.selected = active;
    }
  }
  routeMotionButton.hidden = lines.length === 0;
  const selected = new Set(displayNodes.map(({ city }) => city.cityId));
  const place = selectedPlace && { name: selectedPlace.place.name, coord: selectedPlace.coord };
  map.render({ markers, lines, gaps: [], catalogStations, place, attractions: routePreview ? [] : attractions.pins(),
    cities: [...cities.values()].filter(({ cityId }) => !selected.has(cityId)) });
}

function mapPadding() {
  const rect = panel.getBoundingClientRect();
  return window.matchMedia("(max-width: 767px)").matches
    ? { top: rect.bottom + 16, left: 16, right: 68, bottom: 48 }
    : { left: rect.right + 64, top: 112, right: 114, bottom: 78 };
}

async function loadContext() {
  status.textContent = "正在读取历史数据…";
  const response = await api.loadContext();
  if (!response.ok) {
    status.textContent = errorText(response.error);
    status.append(" ", button("重试", loadContext));
    return;
  }
  setContext(response.data);
  if (!plan) {
    status.textContent = "";
    recalculate();
  } else {
    status.textContent = "已打开保存时的方案，以下时间为北京时间。";
    savedUi.render();
    loadMissingStations();
  }
  await loadCities();
}

function setContext(next) {
  context = next;
  const { coverageStart, coverageEnd } = context.dataset;
  serverTime = Date.parse(context.serverTime);
  contextLoadedAt = performance.now();
  if (!plan && !nodes.length && !departureEdited) departure.value = currentDay();
  transfer.placeholder = `默认 ${context.defaultMinimumTransferMinutes}`;
  if (naturalDates()) {
    departure.min = coverageStart;
    departure.max = context.calendar.planningEnd;
  }
  $("#calendar-range").textContent = context.calendar?.simulationEnabled
    ? `时刻表参考至 ${context.calendar.reliableEnd}，之后按运行规律模拟至 ${departure.max}。实际开行以铁路公告为准。`
    : `时刻表覆盖 ${coverageStart} 至 ${coverageEnd}，仅供规划参考。`;
  const details = $("#dataset-warnings");
  details.querySelector("ul")?.remove();
  details.hidden = true;
  if (context.dataset.warnings?.length) {
    details.hidden = false;
    details.append(el("ul", {}, context.dataset.warnings.map((warning) => el("li", { text: warning }))));
  }
  updateWorkspace();
  search.disabled = false;
}

function directoryItems(directory, version, label, retry) {
  if (version !== context.dataset.version) return;
  const notice = $("#city-directory-status");
  if (!directory.ok) {
    notice.textContent = `地图${label}加载失败。`;
    notice.append(" ", button(`重试加载${label}`, retry));
    return;
  }
  notice.replaceChildren();
  return directory.data.items;
}

async function loadCities() {
  const version = context.dataset.version;
  const items = directoryItems(await api.replayCities(version), version, "城市", loadCities);
  if (!items) return;
  items.sort((a, b) => b.stationCount - a.stationCount)
    .forEach((city) => cities.set(city.cityId, city));
  renderMap();
  await loadMapStations();
}

async function loadMapStations() {
  $("#city-directory-status").replaceChildren();
  const version = context.dataset.version;
  const items = directoryItems(await api.replayStations(version), version, "铁路站", loadMapStations);
  if (!items) return;
  catalogStations = items;
  stationIndex.clear();
  for (const { station } of catalogStations) stationIndex.set(station.stopId, station);
  syncAiInput();
  renderMap();
}

toggle.addEventListener("click", () => setCollapsed(toggle.getAttribute("aria-expanded") === "true"));
for (const name of ["route", "ai"]) {
  const tab = $(`#${name}-tab`);
  tab.addEventListener("click", () => showTab(name));
  tab.addEventListener("keydown", (event) => {
    if (!["ArrowLeft", "ArrowRight", "Home", "End"].includes(event.key)) return;
    event.preventDefault();
    showTab(event.key === "Home" ? "route" : event.key === "End" ? "ai" : name === "ai" ? "route" : "ai", true);
  });
}
aiInput.addEventListener("input", syncAiInput);
aiCancel.addEventListener("click", () => {
  if (aiTurn?.cancel()) aiInput.focus();
});
$("#ai-form").addEventListener("submit", (event) => {
  event.preventDefault();
  runAi(aiInput.value.trim());
});
for (const input of [railStart, railEnd, railRank]) {
  input.addEventListener("change", () => {
    invalidateComparison();
    const trip = trips.get(visibleTrip);
    trip.rank = railRank.value;
    const earliest = railStart.value || undefined;
    const latest = railEnd.value || undefined;
    trip.window = earliest || latest ? { earliest, latest } : undefined;
    const change = { window: trip.window, windowConflict: false };
    if (visibleTrip !== targetTrip) {
      if (trip.aiDraft) Object.assign(trip.aiDraft, change);
      if (trip.aiQueryDraft) Object.assign(trip.aiQueryDraft, change);
      trip.aiPreview = undefined;
    }
    invalidateAi(change, { patchQuery: true });
    recalculate();
  });
}
for (const [input, field] of [[departure, "departureDate"], [transfer, "minimumTransferMinutes"]]) {
  input.addEventListener("input", () => {
    invalidateComparison();
    if (input === departure) { departureEdited = true; updateDays(); }
    if (input === transfer) {
      if (!transfer.validity.valid) {
        invalidateAi();
        return;
      }
      const value = transfer.value === "" ? null : transfer.valueAsNumber;
      const trip = trips.get(visibleTrip);
      const transferChange = { tripTransfer: value, minimumTransferMinutes: value, transferConflict: false };
      trip.transfer = value;
      if (visibleTrip !== targetTrip) {
        if (trip.aiDraft) Object.assign(trip.aiDraft, transferChange);
        if (trip.aiQueryDraft) Object.assign(trip.aiQueryDraft, transferChange);
        trip.aiPreview = undefined;
      }
      invalidateAi(transferChange, { patchQuery: true });
    } else {
      invalidateAi({ [field]: currentAiDraft()[field], referenceDate: departure.value }, { patchQuery: true });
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

function setRouteMotion(playing) {
  $("#terrain").dataset.routeMotion = playing ? "playing" : "paused";
  $("#map-region").dataset.routeMotion = playing ? "playing" : "paused";
  routeMotionButton.setAttribute("aria-pressed", String(playing));
  routeMotionButton.title = playing ? "暂停路线动画" : "播放路线动画";
}

const motionPreference = matchMedia("(prefers-reduced-motion: reduce)");
setRouteMotion(!motionPreference.matches);
motionPreference.addEventListener("change", (event) => setRouteMotion(!event.matches));
routeMotionButton.addEventListener("click", () => setRouteMotion(routeMotionButton.getAttribute("aria-pressed") !== "true"));

$(".map-tools").addEventListener("click", (event) => {
  const action = event.target.closest("button")?.dataset.mapAction;
  if (action === "fit") {
    if (nodes.length || routePreview) map?.fit(mapPadding());
    else map?.fitCountry();
  }
  if (action === "zoom-in") map?.zoomIn();
  if (action === "zoom-out") map?.zoomOut();
});

const refreshTerrain = mountTerrain(currentRoutes, config.terrainSample, new URLSearchParams(location.search).get("terrainPilot") !== "off", {
  api, lookup: stopId => stationIndex.get(stopId) ?? stations.get(stopId),
});

const mapParams = new URLSearchParams(location.search);
function focusTrain(key) {
  if (routePreview) routePreview.selectedTrain = key;
  else selectedTrain = key;
  showTab("route");
  if (comparisonGroup?.comparing && !routePreview) {
    comparisonGroup.comparing = false;
    renderResults();
  }
  editingPlan = undefined;
  updateWorkspace();
  document.getElementById(`${routePreview?.nodes ? "preview-" : ""}train-${key}`)?.focus();
  renderMap();
}

function discardAccountWorkspace() {
  invalidateAi();
  aiTurn = aiDraft = aiQueryDraft = aiPreview = lastUnanswered = undefined;
  sessionTransfer = sessionPreference = appliedSuggestion = undefined;
  trips.clear();
  trips.set(1, {});
  visibleTrip = targetTrip = 1;
  savedUi.reset();
  departureEdited = false;
  nodes.length = 0;
  search.value = aiInput.value = transfer.value = "";
  syncTransferInput();
  departure.value = currentDay();
  clearSearchResults();
  aiLog.replaceChildren();
  renderAiTurn();
  renderAiSummary();
  renderNodes();
  recalculate();
}

function favoriteTargets(cityId) {
  const visits = [];
  for (const [number, entry] of trips) {
    const route = number === visibleTrip ? visibleRoute() : entry.route;
    if (!route || entry.stale || (route.plan && context && route.plan.datasetVersion !== context.dataset.version)) continue;
    const name = entry.saved?.name || route.nodes.map(n => n.city.name).join(" → ");
    route.nodes.forEach((node, index) => {
      if (!index || node.city.cityId !== cityId) return;
      const date = route.plan?.legs[index - 1]?.trains.at(-1)?.arrivalDateTime?.slice(0, 10);
      visits.push({ number, entry, node, index, cityId, version: routeVersion, revision: entry.revision,
        label: ["第 " + number + " 趟", name, "第 " + (index + 1) + " 站 " + node.city.name, date].filter(Boolean).join(" · ") });
    });
  }
  return visits;
}

function addFavorite(visit, item) {
  const { number, entry, node, cityId } = visit;
  const current = favoriteTargets(cityId).some(v => v.entry === entry && v.number === number &&
    v.node === node && v.index === visit.index && v.version === visit.version && v.revision === visit.revision);
  if (!current || routePreview || aiTurn?.state.status === "processing") {
    return "行程已变化或正在预览、处理，请返回当前路线后重新选择。";
  }
  if (number !== visibleTrip || number !== targetTrip) {
    invalidateAi();
    selectAiTarget(number);
    selectVisibleTrip(number);
    renderNodes();
    renderRoute();
    renderAiSummary();
  }
  if (!$("#saved-panel").hidden) $("#saved-back").click();
  showTab("route");
  return attractions.addToStay(node.id, item, cityId);
}

const favorites = mountFavorites({
  api, entry: $("#my-favorites"),
  login: () => accountUi.showLogin("请登录后使用景点收藏夹。"),
  expired: () => accountUi.expireSession(),
  targets: favoriteTargets, add: addFavorite,
  preview: (item, cityId) => !!map && !routePreview && attractions.previewFavorite(item, cityId),
  clearPreview: () => attractions.closeFavoritePreview(),
});

const inspectPlace = createPlaceInspector({ api, favorites, cities });

const accountUi = mountAccount({
  onAccount(owner) {
    inspectPlace.reset();
    favorites.setAccount(owner);
  },
  api,
  entry: $("#account-entry"),
  hasChanges: () => persistenceState().dirty || aiLog.childElementCount > 0 || aiInput.value.length > 0
    || [...trips.values()].some((entry) => entry.revision !== entry.savedRevision),
  beforeLogout: (proceed) => savedUi.guard(proceed),
  discardChanges: discardAccountWorkspace,
  identityChanging: () => invalidateAi(),
});

accountUi.ready.then(() => { $("#my-favorites").disabled = false; });

function edited() {
  const trip = trips.get(visibleTrip);
  trip.revision = (trip.revision ?? 0) + 1;
  trip.failure = trip.matched = undefined;
  savedUi?.render();
}

function conditions() {
  const trip = trips.get(visibleTrip);
  const request = planBody(nodes, departure.value, naturalDates() ? departure.value : plan?.referenceDate ?? currentDay(), applicableTransfer(trip.transfer));
  if (trip.window) request.firstDepartureWindow = trip.window;
  return request;
}

function conditionsKey() {
  const trip = trips.get(visibleTrip);
  return JSON.stringify([conditions(), trip.preference ?? sessionPreference]);
}

function persistenceState() {
  const trip = trips.get(visibleTrip);
  const stale = trip.stale || (plan && context && plan.datasetVersion !== context.dataset.version);
  const mismatch = plan && context && trip.matched !== conditionsKey();
  const legacy = naturalDates() && trip.saved && plan?.legs.some(leg =>
    leg.trains.some(train => !train.trip.calendarSource));
  const dirty = trip.revision !== trip.savedRevision || Boolean(!stale && mismatch);
  let reason = "";
  if (routePreview || aiPreview && !$("#ai-panel").hidden) reason = "预览无法保存，请先采用方案或返回当前路线。";
  else if (stale) reason = plan ? "历史数据版本已变化，保留原方案供核对，需重新计算。"
    : "历史数据版本已变化，请按当前条件重新计算。";
  else if (!context && plan) reason = "正在显示已保存方案，待核对历史数据版本。";
  else if (!plan || plan.emptyReason || plan.legs.length !== nodes.length - 1) reason = "匹配完整行程后可保存。";
  else if (legacy) reason = "已恢复旧版行程，可按出发日重新计算。";
  else if (mismatch) reason = "条件已变化，需重新计算后保存。";
  return { trip, reason, dirty, stale, canRecalculate: Boolean(stale || legacy || mismatch || !context && plan), source: { dataset: context?.dataset,
    route: nodes.length > 1 ? `${nodes[0].city.name} → ${nodes.at(-1).city.name}` : "未命名行程" } };
}

function selectedSnapshot() {
  const trip = trips.get(visibleTrip);
  const { planVersion, ...selected } = plan;
  return { conditions: conditions(), plan: selected, preference: trip.preference ?? sessionPreference,
    suggestedRegion: currentAiDraft().suggestion?.region,
    explanation: trip.explanation ?? `按换乘次数优先匹配，共换乘 ${plan.legs.reduce((sum, leg) => sum + leg.transfers, 0)} 次。`,
    intent: trip.intent ?? "路线规划" };
}

function restoreTrip(detail, existing) {
  invalidateAi();
  planRequest?.abort();
  clearRoutePreview();
  clearSelectedPlace();
  clearSearchResults();
  search.value = "";
  if (existing) {
    const number = [...trips.keys()].find((key) => trips.get(key) === existing);
    selectAiTarget(number);
    selectVisibleTrip(number);
  } else {
    selectAiTarget(visibleTrip);
    expireAiRoute(trips.get(visibleTrip).routeAction);
    clearAiPlanActions();
    aiDraft = aiQueryDraft = aiPreview = lastUnanswered = undefined;
    const trip = {};
    trips.set(visibleTrip, trip);
    const snapshot = detail?.snapshot;
    const request = snapshot?.conditions;
    plan = snapshot?.plan;
    comparisonGroup = selectedTrain = appliedSuggestion = undefined;
    geometry = new Map(Object.entries(snapshot?.geometry ?? {}));
    nodes.splice(0, nodes.length, ...(request?.nodes ?? []).map((input, index) => ({
      id: nextNodeId++, city: snapshot.cities[index], stayDays: input.stayDays ?? undefined,
      arrivalStopId: input.arrivalStopId ?? undefined, departureStopId: input.departureStopId ?? undefined,
    })));
    departureEdited = Boolean(detail);
    departure.value = request?.departureDate ?? currentDay();
    status.textContent = "";
    if (snapshot) {
      const { preference, suggestedRegion, explanation, intent, dataset } = snapshot;
      trip.saved = { ...detail.item, conditions: request, preference, suggestedRegion, explanation, intent, dataset };
      trip.stale = detail.needsRecalculation;
      trip.transfer = request.minimumTransferMinutes;
      trip.window = request.firstDepartureWindow;
      trip.preference = preference ?? "";
      trip.explanation = explanation;
      trip.intent = intent;
      trip.matched = conditionsKey();
      if (suggestedRegion) appliedSuggestion = { region: suggestedRegion, node: nodes.at(-1), applied: true };
      status.textContent = "已打开保存时的方案，以下时间为北京时间。";
      loadMissingStations();
    }
    syncTransferInput();
  }
  showTab("route", true);
  renderNodes();
  renderResults();
  renderAiSummary();
  renderMap();
  if (plan) map?.fit(mapPadding());
  $("#route-panel").scrollTop = 0;
}

async function refreshSavedPlan() {
  const { trip, stale } = persistenceState();
  if (stale || !context) {
    const version = routeVersion;
    const selected = plan;
    const response = await api.loadContext();
    if (version !== routeVersion || trip !== trips.get(visibleTrip) || plan !== selected) return;
    if (!response.ok) {
      status.textContent = errorText(response.error);
      return;
    }
    if (context?.dataset.version !== response.data.dataset.version) {
      setContext(response.data);
      cities.clear();
      stations.clear();
      stationLists.clear();
      catalogStations = [];
      void loadCities();
      for (const { city } of nodes) loadStations(city.cityId);
    }
  }
  invalidateAi();
  edited();
  recalculate();
}

savedUi = mountItineraries({ api, account: accountUi, current: persistenceState, selection: selectedSnapshot,
  restore: restoreTrip, trips, expand: () => setCollapsed(false), recalculate: refreshSavedPlan });

initMapController({
  container: $("#map-canvas"), sourceEl: $("#map-source"), noticeEl: $("#map-status"),
  config, forceMode: mapParams.get("map"), simulateFailure: { failNext: mapParams.get("mapfail") === "1" },
  callbacks: {
    onCityClick(cityId, keyboard) {
      addMapLocation(cities.get(cityId), null, keyboard);
    },
    onStationClick: chooseMapStation,
    onHotspotClick: pickHotspot,
    onInspect: inspectPlace,
    onTimelineClick: (key, stopId) => selectStation(key, stopId, false),
    onMarkerClick: focusNode,
    onLineClick: focusTrain,
  },
}).then((controller) => {
  map = controller;
  renderMap();
  if (selectedPlace) map.locatePlace(mapPadding());
});
loadContext();
