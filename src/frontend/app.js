import { mountLive, describeLive } from "./live.js?v=live9";
/* 统一城市行程。新规划按北京时间自然日查车。 */
import { journeyCard, timeline } from "./atlas.js?v=route25";
import { mountTerrain } from "./terrain.js?v=window1";
import config from "./config.js";
import { createApi, errorText } from "./api.js?v=stations1";
import { mountItineraries } from "./saved-itineraries.js?v=route25";
import { gcj02ToWgs84, initMapController } from "./map.js?v=route25";
import { createAttractions } from "./attractions.js?v=20261220-map";
import { createPlaceInspector } from "./place-inspector.js";
import { mountFavorites } from "./favorites.js?v=20261220-map";
import { closeModal, el, ICONS, openModal } from "./ui.js";
import { mergeIntent, mergeManualStops, questions } from "./ai-itinerary.js?v=route25";
import { AiTurnError, createAiTurn, requireAiResponse } from "./ai-turn.js";
import { matchesRailDispatch } from "./ai-plan-receipt.js";
import { diagnose } from "./ai-diagnosis.js";

import { railNodes, travelSummary } from "./ai-travel.js";
import { requestAiRailTurn } from "./ai-rail-turn.js";

import { mountAccount } from "./auth.js?v=agent1";
import { agentCandidates, cancelAgent, requestAgent } from "./agent.js";
import { mountHistory } from "./agent-history.js";

const $ = (selector) => document.querySelector(selector);
const api = createApi({ live: true });
const panel = $("#workspace-panel");
const itinerary = $("#itinerary");
const results = $("#replay-results");
const visibleResults = () => results;
const status = $("#query-status");
const search = $("#location-search");
const suggestions = $("#location-results");
const placeSearch = $("#place-search");
const placeStatus = $("#place-status");
const placeResults = $("#place-results");
const placeDetails = $("#place-details");
const departure = $("#departure-date");
const preferenceToggle = $("#preference-toggle");
preferenceToggle.onclick = () => {
  const options = $("#rail-options");
  options.hidden = !options.hidden;
  preferenceToggle.setAttribute("aria-expanded", String(!options.hidden));
};
departure.onclick = event => { if (event.isTrusted) departure.showPicker?.(); };
let serverTime, contextLoadedAt;
// Older servers only accept historical requests. Preserve their reference anchor.
const naturalDates = () => context?.dateMode === "NATURAL_DATE";
function currentDay() {
  if (!serverTime) return context?.today ?? context?.defaultReferenceServiceDate ?? "";
  return new Date(serverTime + performance.now() - contextLoadedAt + 8 * 3600000)
    .toISOString().slice(0, 10);
}
function updateDays() {
  if (!context) return;
  const date = departure.valueAsDate;
  $("#route-day").textContent = date ? `${date.getUTCMonth()+1}月${date.getUTCDate()}日` : "出发日期";
  $("#route-weekday").textContent = date ? "周" + "日一二三四五六"[date.getUTCDay()] : "";
  $("#calendar-note").textContent = plan ? "历史行程按保存日期展示，重查会使用动态数据。" : "";
}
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
let geometry = new Map();
let searchRequest;
let placeRequest;
let selectedPlace;
let searchTimer;
let composingSearch = false;
let selectedTrain;
let aiTurn;
let agentTurn, chats, travelTask;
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
  busy: () => Boolean(agentTurn),
  run: message => { showTab("ai"); runAgent(message); },
  fit: points => {
    if (window.matchMedia("(max-width: 767px)").matches) setCollapsed(true);
    map?.fit(mapPadding(), points);
  },
  goRoute: id => {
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
  for (const slot of panel.querySelectorAll("[data-stay]")) slot.remove();
  const cards = $("#route-editor").hidden ? results.querySelectorAll(".replay-leg") : [...itinerary.children].slice(1);
  nodes.slice(1).forEach((node, index) => cards[index]?.append(attractions.slot(node.id)));
  attractions.render();
}

function updateWorkspace() {
  const shown = plan;
  const adopted = trips.get(visibleTrip)?.liveChoice;
  $("#live-selection").textContent = adopted && JSON.stringify(adopted.body)===JSON.stringify(liveInput())
    ? "已采用 · " + adopted.segments.map(t=>t.trainCode + " " + t.from + " → " + t.to +
      " " + t.departureAt.slice(5,16).replace("T"," ")).join("\n") : "";
  const editing = !plan || plan.emptyReason || editingPlan===plan;
  $("#route-editor").hidden = !editing;
  $("#live-rail").hidden = !editing;
  mountStaySlots();
  results.hidden = Boolean(editing && plan);
  const mode = $("#edit-mode");
  mode.hidden = !plan;
  mode.textContent = editing ? "返回历史结果" : "编辑行程";
  $("#journey-card").replaceChildren(...(editing ? [] : [journeyCard({ nodes, plan })]));
  updateDays();
  const dataset = trips.get(visibleTrip)?.saved?.dataset;
  const source = dataset && shown?.datasetVersion === dataset.version ? dataset : context?.dataset;
  $("#dataset-summary").textContent = [shown?.datasetVersion ?? source?.version, source?.attribution, source?.sourceUrl]
    .filter(Boolean).join(" · ") || "正在读取铁路目录…";
}

$("#edit-mode").addEventListener("click", () => {
  editingPlan = editingPlan === plan ? undefined : plan;
  updateWorkspace();
  renderMap();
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
  stationFocus = { key, stopId, plan: plan };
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
  editingPlan = plan;
  updateWorkspace();
  $("#node-details").open = true;
  focusCard(document.getElementById(`visit-${nodeId}`), control);
}

function editNodes(previous, focusId, control) {
  if (origin() && destination()) for (const node of nodes) {
    delete node.pendingEnd;
    delete node.viaOnly;
  }
  edited();
  const current = currentAiDraft();
  const patch = aiDraft && targetTrip === visibleTrip ? mergeManualStops(aiDraft, previous, nodes, current.stops) : {};
  if (origin(previous) !== current.origin) patch.origin = current.origin;
  if (destination(previous) !== current.destination) {
    patch.destination = current.destination;
    patch.suggestion = current.suggestion;
  }
  invalidateAi(patch);
  renderNodes();
  recalculate();
  if (focusId) focusNode(focusId, control);
}

const originButton = $("#route-origin"), destinationButton = $("#route-destination"), viaButton = $("#route-via");
const searchHint = search.placeholder;
let picking;
function endPick() {
  picking?.removeAttribute("aria-pressed");
  picking = undefined;
  search.placeholder = searchHint;
}
for (const [control, label] of [[originButton,"出发地"],[destinationButton,"目的地"],[viaButton,"途经地"]]) {
  control.onclick = () => {
    endPick();
    picking = control;
    control.setAttribute("aria-pressed", "true");
    search.placeholder = `${label}：输入城市或车站`;
    search.value = "";
    clearSearchResults();
    search.focus();
  };
}
document.addEventListener("focusin", event => {
  if (picking && !event.target.closest(".replay-search, #map-canvas")) endPick();
});
// Unfilled endpoints are editor state, never placeholder cities in a rail request.
const origin = (path = nodes) => path[0]?.pendingEnd || path[0]?.viaOnly ? undefined : path[0];
function destination(path = nodes) {
  const last = path.at(-1);
  return last?.pendingEnd || (path.length > 1 && !last.viaOnly) ? last : null;
}
function renderEndpoints() {
  const from = origin(), to = destination();
  originButton.querySelector("strong").textContent = stations.get(from?.departureStopId)?.stopName ?? from?.city.name ?? "选择城市";
  destinationButton.querySelector("strong").textContent = stations.get(to?.arrivalStopId)?.stopName ?? to?.city.name ?? "选择城市";
  $("#route-swap").disabled = !from || !to;
  $("#node-details").hidden = !nodes.length;
  const via = nodes.filter(node => node !== from && node !== to);
  $("#node-details summary").textContent = via.length ? "途经 " + via.map(n => n.city.name).join("、") : "指定车站与停留";
}
$("#route-swap").onclick = () => {
  const previous = [...nodes];
  const from = origin(), to = destination();
  from.arrivalStopId = from.departureStopId;
  to.departureStopId = to.arrivalStopId;
  nodes[0] = to;
  nodes[nodes.length-1] = from;
  editNodes(previous);
};
function addCity(city, station, target = picking) {
  endPick();
  showTab("route");
  const previous = [...nodes];
  const node = { id: nextNodeId++, city, arrivalStopId: station?.stopId, departureStopId: station?.stopId };
  const from = origin(), to = destination();
  if (target === viaButton) {
    node.viaOnly = true;
    nodes.splice(to ? nodes.length - 1 : nodes.length, 0, node);
  } else if (target === originButton || !target && !from) {
    nodes.splice(0, from ? 1 : 0, node);
  } else if (target === destinationButton && to) {
    nodes[nodes.length-1] = node;
  } else {
    if (!from) node.pendingEnd = true;
    nodes.push(node);
  }
  if (station) stations.set(station.stopId, station);
  editNodes(previous);
  if (!stationLists.has(city.cityId)) loadStations(city.cityId);
  target?.focus();
}

function mapFocusTarget() {
  if (panel.dataset.compact === "true") return toggle;
  return $("#route-panel").hidden ? $("#ai-tab") : search;
}

function addMapLocation(city, station, keyboard, target = picking) {
  const existing = nodes.find((node, index) => node.city.cityId === city.cityId && (!station ||
    (index > 0 && node.arrivalStopId === station.stopId) ||
    ((index === 0 || index < nodes.length - 1) && node.departureStopId === station.stopId)));
  if (existing && !target) {
    focusNode(existing.id);
    return;
  }
  addCity(city, station, target);
  if (keyboard && !target) mapFocusTarget().focus();
}

function chooseMapStation(matches, keyboard) {
  if (matches.length === 1) {
    const { cityId, station } = matches[0];
    addMapLocation(cities.get(cityId), station, keyboard);
    return;
  }
  // Opening the station chooser moves focus out of search and ends picking.
  const target = picking;
  const choices = matches.map(({ cityId, station }) => {
    const city = cities.get(cityId);
    return el("li", {}, button(stationLabel(city, station), () => {
      closeModal({ restoreFocus: false });
      addMapLocation(city, station, true, target);
    }));
  });
  openModal({ title: "选择铁路站", previousFocus: target ?? mapFocusTarget(), initialFocus: choices[0].firstElementChild,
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
      renderEndpoints();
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
  renderEndpoints();
  const focus = document.activeElement?.closest(".replay-node");
  const control = document.activeElement?.dataset.control;
  itinerary.replaceChildren(...nodes.map((node, index) => {
    const first = index === 0;
    const last = index === nodes.length - 1;
    const role = node === origin() ? "起点" : node === destination() ? "终点" : "停留";
    const entry = stationLists.get(node.city.cityId);
    const incomplete = !origin() || !destination();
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
          actionButton("arrowUp", "上移", () => move(-1, "arrowUp"), first || incomplete && (!node.viaOnly || !nodes[index-1].viaOnly)),
          actionButton("arrowDown", "下移", () => move(1, "arrowDown"), last || incomplete && (!node.viaOnly || !nodes[index+1].viaOnly)),
          actionButton("trash", "移除", () => {
            const previous = [...nodes];
            nodes.splice(index, 1);
            editNodes(previous, (nodes[index] ?? nodes.at(-1))?.id, "trash");
            if (!nodes.length) search.focus();
          }))),
      el("div", { class: "replay-node-stations" },
        role !== "起点" && stationSelect(node, "arrivalStopId", "到站", entry?.items),
        role !== "终点" && stationSelect(node, "departureStopId", "发站", entry?.items)));
    if (role === "停留") {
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
    placeSearch.hidden = Boolean(picking);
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
        const globalSearch = !picking;
        addCity(city, stop);
        if (globalSearch) search.focus();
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
  $("#live-seat").value = trip.seatType ?? "";
  $("#live-stock").checked = Boolean(trip.availableOnly);
  transfer.value = applicableTransfer(trips.get(visibleTrip).transfer) ?? "";
}

function recalculate() {
  const trip = trips.get(visibleTrip);
  trip.explanation = trip.intent = trip.matched = undefined;
  trip.stale = false;
  live.clear();
  plan = selectedTrain = undefined;
  geometry = new Map();
  status.textContent = "";
  renderRoute();
  if (!context || !origin() || !destination()) return;
  return live.refresh();
}

function renderRoute() {
  renderResults();
  renderMap();
}

function invalidateComparison() {
  edited();
  live.clear();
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
  const shapes = geometry;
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
  const processing = Boolean(agentTurn);
  aiSend.disabled = processing || chats?.busy || !aiInput.value.trim();
  aiInput.disabled = $("#chat-new").disabled = $("#chat-history").disabled = !chats || chats.busy;
  aiCancel.hidden = !processing;
}

function renderAiTurn(state, retry) {
  savedUi?.render();
  const labels = {
    processing: state?.message ?? (state?.phase === "attraction" ? "正在核对停留景点…"
      : state?.phase === "rail" ? "正在匹配铁路行程…" : "AI 正在理解行程…"),
    needs_input: "待补充行程条件。",
    completed: "",
    failed: state?.message,
    cancelled: state?.reason === "route_changed" ? "行程已手动修改，已结束本轮。" : "已取消本轮。",
  };
  aiStatus.dataset.state = state?.status ?? "";
  aiStatus.dataset.reason = state?.reason ?? "";
  aiStatus.dataset.calls = state?.calls ?? 0;
  aiStatus.dataset.routeVersion = routeVersion;
  delete aiStatus.dataset.persistedFailure;
  aiStatus.textContent = labels[state?.status] ?? "";
  const canRecover = retry && (state?.status === "failed" || state?.status === "cancelled");
  aiRecovery.replaceChildren();
  aiRecovery.hidden = !canRecover;
  if (canRecover) {
    aiRecovery.append(button("重试", retry), button("手动编辑", () => {
      editingPlan = plan;
      showTab("route", true);
      updateWorkspace();
      $("#route-panel").scrollTop = 0;
    }));
  }
  syncAiInput();
  renderAiSummary();
}

function resetAgent() {
  agentTurn?.cancel();
  travelTask = undefined;
  lastUnanswered = undefined;
  aiLog.replaceChildren();
  aiInput.value = "";
  renderAiTurn();
}

async function refreshTickets(batch, option, segment) {
  if (agentTurn || chats.busy) throw new Error("请等本轮结束后刷新。");
  const chat = chats.item;
  const data = await chats.request(`/${chat.id}/batches/${batch}/tickets`, "POST", {
    baseVersion: chat.version, option, segment,
  }).catch(e => {
    if (chats.item === chat && [401,404].includes(e.status)) chats.error(e, chat.id);
    throw e;
  });
  if (chats.item !== chat || data.item.id !== chat.id || data.batch !== batch) return;
  chats.select(data.item);
  return data;
}

function restoreMessages(page, before, earlier) {
  if (!before) { travelTask = page.task; renderAiSummary(); }
  const height = aiLog.scrollHeight, top = aiLog.scrollTop;
  aiLog.querySelector(".chat-earlier")?.remove();
  const anchor = aiLog.firstChild;
  if (earlier) {
    earlier.classList.add("chat-earlier");
    aiLog.prepend(earlier);
  }
  for (const row of page.messages) {
    const user = addAiMessage("user", row.message);
    const reply = addAiMessage(row.result?.notice || (row.outcome && row.outcome !== "result") ? "system" : "assistant", row.reply);
    if (row.result?.candidates?.length) {
      const cards = agentCandidates(row.result, liveNow, refreshTickets);
      if (cards) reply.append(cards);
    }
    if (anchor) anchor.before(user, reply);
  }
  aiLog.scrollTop = before ? top + aiLog.scrollHeight - height : aiLog.scrollHeight;
}

async function runAgent(message) {
  if (agentTurn || chats.busy || !message || message.length > aiInput.maxLength) return;
  const input = aiInput.value;
  const controller = new AbortController();
  const owner = chats.owner, conversationId = chats.item?.id;
  const body = { requestId: crypto.randomUUID(), conversationId, baseVersion: chats.item?.version, routeVersion, message };
  const state = { status: "processing", calls: 0, message: "正在连接旅行智能体…" };
  let draft, sent = false;
  const turn = agentTurn = { cancel };
  const timer = setTimeout(() => cancel("timeout"), 80000);
  const current = () => agentTurn === turn && routeVersion === body.routeVersion;
  const retry = () => runAgent(aiInput.value.trim() || message);
  function finish(status, reason, message) {
    clearTimeout(timer);
    agentTurn = undefined;
    if (status !== "completed") draft?.remove();
    renderAiTurn({ ...state, status, reason, message }, retry);
  }
  function cancel(reason = "user_cancelled") {
    if (agentTurn !== turn) return;
    controller.abort();
    if (sent) void cancelAgent(body.requestId, owner);
    if (reason === "timeout") finish("failed", reason, "本轮请求超时，请重试或手动查车。");
    else if (reason === "disconnected") finish("failed", reason, "对话连接中断，请重试或手动查车。");
    else finish("cancelled", reason);
  }
  function progress(update) {
    if (!current()) return;
    if (update.item) return chats.select(update.item);
    if (update.text != null) {
      draft ??= addAiMessage("assistant", "");
      draft.firstElementChild.append(update.text);
      aiLog.scrollTop = aiLog.scrollHeight;
    } else {
      Object.assign(state, update);
      aiStatus.dataset.calls = state.calls;
      aiStatus.textContent = state.message;
    }
  }
  // The status line is about to be reused. Keep the server's terminal notice beside its question,
  // just as restoring this chat would; don't turn a client disconnect into a stored reply.
  if (aiStatus.dataset.persistedFailure === "true") {
    addAiMessage("system", aiStatus.textContent);
    lastUnanswered = undefined;
  }
  if (lastUnanswered !== message) addAiMessage("user", message);
  lastUnanswered = message;
  renderAiTurn(state);
  try {
    const session = await accountUi.refresh();
    if (!current()) return;
    if (!session.ok && session.httpStatus !== 401) return finish("failed", "session", "无法核对登录状态，请重试。");
    sent = true;
    const result = await requestAgent(body, controller.signal, progress, owner);
    if (!current()) return;
    if (result.type === "cancelled") return finish("cancelled", "user_cancelled");
    if (result.type === "failed") {
      if (result.httpStatus === 401 || (conversationId && result.httpStatus === 404) || ["deleted","session_expired"].includes(result.error?.code)) {
        chats.reset();
        void accountUi.refresh();
        return renderAiTurn({ status: "failed", message: "对话已失效，请重新输入出行条件。" });
      }
      finish("failed", result.error?.code, result.error?.message || "旅行智能体暂不可用，请重试或手动查车。");
      if (result.conversationId) aiStatus.dataset.persistedFailure = "true";
      return;
    }
    if (result.datasetVersion && context && result.datasetVersion !== context.dataset.version) {
      return finish("failed", "dataset_changed", "铁路目录已更新，请刷新页面后重查。");
    }
    const cards = agentCandidates(result, liveNow, refreshTickets);
    chats.select(result.item ?? { id: result.conversationId });
    travelTask = result.task;
    lastUnanswered = undefined;
    draft ??= addAiMessage("assistant", "");
    draft.firstElementChild.textContent = result.reply;
    if (result.notice) draft.dataset.role = "system";
    if (cards) draft.append(cards);
    if (aiInput.value === input) aiInput.value = "";
    finish("completed");
    aiLog.scrollTop = Math.min(aiLog.scrollHeight, draft.offsetTop - aiLog.offsetTop);
  } catch {
    cancel("disconnected");
  }
}

function editAiNode(node, field) {
  invalidateComparison();
  const update = (candidate) => ({ ...candidate, [field]: node[field] });
  let changes;
  if (aiDraft) {
    if (node === origin()) {
      changes = { origin: update(aiDraft.origin?.id === node.id ? aiDraft.origin : node) };
    } else if (node === destination()) {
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
  if (agentTurn) agentTurn.cancel("route_changed");
  else if (!aiTurn?.cancel("route_changed")) {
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
  const chosenDate = !newItinerary && (route?.departureEdited || origin(ordered) && destination(ordered)) ? route.departureDate : null;
  const end = destination(ordered);
  return {
    travel, lastStop: newItinerary ? undefined : trip.lastStop,
    origin: origin(ordered), destination: end,
    stops: ordered.filter((node,i) => node.viaOnly || i > 0 && i < ordered.length - 1), targetTrip: number,
    pendingStops: [], unresolved: {},
    departureDate: chosenDate, referenceDate: naturalDates() ? chosenDate : route?.referenceDate ?? context?.defaultReferenceServiceDate,
    tripTransfer: trip.transfer, window: trip.window, tripPreference: trip.preference,
    minimumTransferMinutes: applicableTransfer(trip.transfer),
    preference: trip.preference ?? sessionPreference,
    suggestion: end === route?.appliedSuggestion?.node ? route?.appliedSuggestion : null,
  };
}

function describeAiNode(node) {
  if (!node) return null;
  const codes = [node.arrivalStopId, node.departureStopId].filter(Boolean);
  const labels = [...new Set(codes)].map((code) => stations.get(code)?.stopName ?? code);
  return `${node.city.name}${labels.length ? `（${labels.join("、")}）` : ""}`;
}

function renderAiSummary() {
  const summary = $("#ai-summary");
  if (travelTask) {
    const t = travelTask;
    const route = [t.origin, ...(t.via || []).map(v => `${v.city}停${v.stayDays}天`), t.destination].filter(Boolean).join(" → ");
    const labels = [route, t.fromStation, t.toStation, t.travelDate, t.earliest && `不早于 ${t.earliest}`,
      t.latest && `不晚于 ${t.latest}`, t.seatType, t.availableOnly && "仅看有票", t.budget && `预算 ¥${t.budget}`,
      t.minimumTransferMinutes && `换乘至少 ${t.minimumTransferMinutes} 分钟`,
      t.pricePreference && "有费用偏好", t.timePreference && "有时间偏好", t.constraints && "有其他要求",
      t.pending && "有待确认条件"].filter(Boolean);
    summary.hidden = !labels.length;
    summary.querySelector("summary").textContent = `本趟条件${route ? "：" + route : ""}`;
    summary.querySelector("p").textContent = labels.join(" · ");
    return;
  }
  const draft = aiQueryDraft ?? aiDraft ?? currentAiDraft(false, targetTrip);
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
  summary.querySelector("summary").textContent = aiQueryDraft ? "待查询条件" : aiDraft ? "待规划条件" : "手动行程（不会发送给助手）";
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
  const source = trips.get(number);
  const valid = number!==visibleTrip || JSON.stringify(source.liveChoice?.body)===JSON.stringify(liveInput());
  const refs = (valid && source.liveChoice ? source.liveChoice.segments : null)
    ?? (source.revision===source.savedRevision ? source.saved?.liveSegments : null);
  if (refs) return "已选行程 · 北京时间，余票和价格请重新查询。\n" +
    refs.map(t=>t.trainCode+" "+t.from+" "+t.departureAt.slice(0,16)+" → "+t.to+" "+t.arrivalAt.slice(0,16)).join("\n");
  const route = number === visibleTrip ? visibleRoute() : trips.get(number).route;
  const preview = aiPreview?.previewVersion === routeVersion && aiPreview.targetTrip === number ? aiPreview : null;
  const plan = preview?.previewPlan ?? route?.plan;
  const geometry = preview?.previewGeometry ?? route?.geometry;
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
  if (!queryOnly && (aiQueryDraft || intent.operation === "MODIFY") && !Object.entries(rules).some(([key, value]) => key !== "targetTrip" && (key==="availableOnly" ? value!=null : value)) &&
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
  draft.seatType = rules.seatType==="不限" ? "" : rules.seatType ?? draft.seatType ?? trip.seatType;
  draft.availableOnly = rules.availableOnly ?? draft.availableOnly ?? trip.availableOnly ?? false;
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
  const missing = questions(draft,currentDay(),"9999-12-31");
  if (draft.windowConflict || (draft.window?.earliest && draft.window.latest && draft.window.earliest > draft.window.latest)) {
    missing.push("首班车时段有冲突或跨午夜。请确认实际出发日期，以及该日的北京时间范围。");
  }
  if (draft.transferConflict) missing.push("请确认一个最短换乘间隔（正整数分钟）。");
  const alternatives = resolveRailAlternatives(draft, missing);
  return { question: missing[0], alternatives };
}

async function requestAiDraft(draft, turn, message, acknowledgment) {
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
  draft.dispatch.live = {seatType:draft.seatType || null,availableOnly:Boolean(draft.availableOnly),
    rank:trips.get(draft.targetTrip).rank ?? ""};
  return requestAiRailTurn(api, turn, draft.dispatch);
}

const cityNameFor = (id) => cities.get(id)?.name;
const invalidRailReceipt = () => new AiTurnError("invalid_receipt", "本轮铁路结果无法核实，请重试。");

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

function settleAiRailResult(turn,draft,result) {
  const receipt = result.receipt;
  if (!receipt && result.reason) throw new AiTurnError(result.reason,"本轮查询已停止，请重试。");
  if (!receipt || result.requestId!==turn.state.id || result.itineraryVersion!==routeVersion ||
      result.targetTrip!==targetTrip || draft.targetTrip!==targetTrip || result.operation!==draft.operation ||
      result.boundary!==draft.boundary || !matchesRailDispatch({request:receipt.request,calls:result.calls},draft.dispatch))
    throw invalidRailReceipt();
  const { request, batch } = receipt;
  if (batch.datasetVersion!==request.datasetVersion) throw invalidRailReceipt();
  const choice = batch.candidates[0];
  const options = draft.dispatch.live;
  const selected = draftFromRailRequest(draft,request);
  const summary = travelSummary(selected,{departureDate:request.departureDate,legs:choice.plan.legs.map(l=>({
    trains:l.trains.map(t=>({arrivalDateTime:t.arrivalAt}))}))});
  const facts = describeLive(choice.plan,options.seatType);
  const number = draft.targetTrip;
  if (!choice.id || summary.error) {
    addAiMessage("assistant",[facts,summary.error].filter(Boolean).join("\n"));
    return () => turn.needsInput();
  }
  const signature = JSON.stringify([options.seatType,options.availableOnly,choice.plan.trains.map(t=>
    [t.trainNo,t.trainCode,t.fromCode,t.toCode,t.departureAt,t.arrivalAt])]);
  const changed = draft.liveSignature && draft.liveSignature!==signature;
  const preview = draft.boundary==="QUERY_ONLY" || changed;
  if (changed) addAiMessage("assistant","复查时车次或条件已变化，请核对新方案后再采用。");
  const version = routeVersion;
  const apply = () => {
    if (turn!==aiTurn || version!==routeVersion || number!==targetTrip ||
        batch.candidates.some(c=>c.plan.trains.some(t=>Date.parse(t.tickets.queriedAt)+30000<=liveNow()))) {
      addAiMessage("assistant","查询已失效，请按当前条件重查。");
      return false;
    }
    selectVisibleTrip(number);
    const trip = trips.get(number);
    nodes.splice(0,nodes.length,...railNodes(selected).map(n=>({...n,id:n.id ?? nextNodeId++})));
    Object.assign(trip,{ travel:selected.travel,lastStop:selected.lastStop,preference:selected.tripPreference,
      transfer:selected.tripTransfer,window:selected.window,stale:false,rank:options.rank,
      seatType:options.seatType,availableOnly:options.availableOnly });
    departure.value=request.departureDate;
    departureEdited=true;
    syncTransferInput();
    plan=selectedTrain=aiDraft=aiQueryDraft=aiPreview=undefined;
    appliedSuggestion=selected.suggestion && {...selected.suggestion,node:nodes.at(-1)};
    geometry=new Map();
    routeVersion++;
    clearAiPlanActions();
    renderNodes();
    renderRoute();
    live.accept(batch,0);
    loadMissingStations();
    renderAiSummary();
    map?.fit(mapPadding());
    return true;
  };
  if (preview) {
    aiQueryDraft=selected;
    aiPreview={...selected,previewVersion:version,liveSignature:signature};
  } else if (!apply()) return () => turn.needsInput();
  const action=button(preview ? "采用方案" : "查看路线",()=>{
    if (preview && !apply()) return;
    if (trips.get(number).liveChoice?.id===choice.id && visibleTrip===number) showTab("route",true);
  },{"data-ai-suggestion":""});
  const others = draft.operation==="COMPARE" ? batch.candidates.slice(1,3).map(item=>
    describeLive(item.plan,options.seatType)) : [];
  addAiMessage("assistant",["第 " + number + " 趟 · " + (preview ? "查询结果，原行程未修改" : "已采用"),
    summary.text,facts,...others].filter(Boolean).join("\n"),action);
  return () => turn.complete();
}

// Legacy planner retained for migration comparisons only; no UI entry or fallback.
async function runAi(message, acceptedDraft, forced) {
  if (aiTurn?.state.status === "processing" || !catalogStations.length || (!message && !acceptedDraft)) return;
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
    const browsingDraft = Boolean(draft && (draft.boundary==="QUERY_ONLY" || !result?.receipt?.batch?.candidates?.[0]?.id));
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
  const displayNodes = nodes;
  if (editingPlan !== plan) editingPlan = undefined;
  if (stationFocus?.plan !== (plan)) stationFocus = undefined;
  updateWorkspace();
  savedUi?.render();
  if (plan?.planVersion) results.dataset.planVersion = plan.planVersion;
  else delete results.dataset.planVersion;
  const container = visibleResults();
  if (container === results) results.replaceChildren();
  if (!plan) return;
  const shownPlan = plan;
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
      section.append(el("div", { class: "replay-train", dataset: { trainKey: key }, attrs: { id: `train-${key}`, tabindex: "-1" } },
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
  return { ...planBody(origin() && destination() ? nodes : [], departure.value, null, transfer.value ? Number(transfer.value) : (context?.defaultMinimumTransferMinutes ?? 30)),
    rank: railRank.value, travelDate: departure.value, earliest: $("#rail-start").value || null, latest: $("#rail-end").value || null,
    seatType: $("#live-seat").value || null, availableOnly: $("#live-stock").checked };
}
const liveNow = () => serverTime ? serverTime + performance.now() - contextLoadedAt : Date.now();
const live = mountLive(liveInput, () => [visibleTrip, routeVersion], () => { renderMap(); savedUi?.render(); },
  liveNow,
  (id,result,body) => {
    agentTurn?.cancel("route_changed");
    const trip = trips.get(visibleTrip);
    plan=undefined;
    results.replaceChildren();
    trip.stale=false;
    trip.liveChoice = { id, body, segments: result.trains.map(({trainCode,from,to,departureAt,arrivalAt}) =>
      ({trainCode,from,to,departureAt,arrivalAt})) };
    edited();
    updateWorkspace();
  }, () => {
    Object.assign(trips.get(visibleTrip),{seatType:$("#live-seat").value,availableOnly:$("#live-stock").checked});
    invalidateComparison(); invalidateAi(); recalculate();
  }, () => nodes.map(n => n.city.name), () => map?.fit(mapPadding()));

function currentRoutes() {
  if (live.view()) return live.view();
  const active = plan;
  const shapes = geometry;
  const focus = selectedTrain;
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
  const displayNodes = nodes;
  const canvas = $("#map-canvas");
  if (plan?.planVersion) canvas.dataset.planVersion = plan.planVersion;
  else delete canvas.dataset.planVersion;
  if (!map) return;
  const dynamic = live.view();
  const shownPlan = dynamic ? null : plan;
  const markers = [];
  const { lines } = currentRoutes();
  displayNodes.forEach((node, index) => {
    const first = node === origin();
    const last = node === destination();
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
  map.render({ markers, lines, gaps: [], catalogStations, place, attractions: attractions.pins(),
    cities: [...cities.values()].filter(({ cityId }) => !selected.has(cityId)) });
}

function mapPadding() {
  const rect = panel.getBoundingClientRect();
  return window.matchMedia("(max-width: 767px)").matches
    ? { top: rect.bottom + 16, left: 16, right: 68, bottom: 48 }
    : { left: rect.right + 64, top: 112, right: 114, bottom: 78 };
}

async function loadContext() {
  status.textContent = "正在读取铁路目录…";
  const response = await api.loadContext();
  if (!response.ok) {
    status.textContent = errorText(response.error);
    status.append(" ", button("重试", loadContext));
    return;
  }
  setContext(response.data);
  if (!plan && !trips.get(visibleTrip).saved) {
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
  departure.removeAttribute("max");
  $("#calendar-range").textContent = "新行程按北京时间查询。预售日期以铁路查询日历为准。历史数据用于城市目录、轨迹和已保存的旧行程。";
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
  agentTurn?.cancel();
  aiInput.focus();
});
window.addEventListener("pagehide", () => agentTurn?.cancel());
$("#ai-form").addEventListener("submit", (event) => {
  event.preventDefault();
  runAgent(aiInput.value.trim());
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
  const previous = picking;
  endPick();
  search.value = "";
  clearSearchResults();
  (previous ?? search).focus();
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
    if (nodes.length) map?.fit(mapPadding());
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
  showTab("route");
  if (key.startsWith("live")) { live.focus(key); return; }
  selectedTrain=key;
  editingPlan = undefined;
  updateWorkspace();
  document.getElementById(`train-${key}`)?.focus();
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
  if (!current || aiTurn?.state.status === "processing") {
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
  preview: (item, cityId) => !!map && attractions.previewFavorite(item, cityId),
  clearPreview: () => attractions.closeFavoritePreview(),
});

const inspectPlace = createPlaceInspector({ api, favorites, cities });

chats = mountHistory({ clear: resetAgent, restore: restoreMessages, stop: () => agentTurn?.cancel(), sync: syncAiInput,
  recheck: () => accountUi.refresh() });
syncAiInput();
const accountUi = mountAccount({
  onAccount(owner, expired) {
    if (expired) chats.reset();
    else chats.identify(owner);
    inspectPlace.reset();
    favorites.setAccount(owner);
  },
  api,
  entry: $("#account-entry"),
  hasChanges: () => persistenceState().dirty || aiInput.value.length > 0
    || [...trips.values()].some((entry) => entry.revision !== entry.savedRevision),
  beforeLogout: (proceed) => savedUi.guard(proceed),
  discardChanges: discardAccountWorkspace,
  identityChanging: () => invalidateAi(),
  sessionChanged: chats.reset,
});

accountUi.ready.then(() => { $("#my-favorites").disabled = false; });

function edited() {
  const trip = trips.get(visibleTrip);
  if (trip.liveChoice && JSON.stringify(trip.liveChoice.body)!==JSON.stringify(liveInput())) trip.liveChoice=undefined;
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
  const dynamic = trip.liveChoice && JSON.stringify(trip.liveChoice.body)===JSON.stringify(liveInput());
  const legacy = naturalDates() && trip.saved && plan?.legs.some(leg =>
    leg.trains.some(train => !train.trip.calendarSource));
  const dirty = trip.revision !== trip.savedRevision || Boolean(!stale && mismatch);
  let reason = "";
  if (live.previewing() || aiPreview && !$("#ai-panel").hidden) reason = "预览无法保存，请先采用方案或返回当前路线。";
  else if (stale) reason = plan ? "历史数据版本已变化，保留原方案供核对，需重新计算。"
    : "历史数据版本已变化，请按当前条件重新计算。";
  else if (!context && plan) reason = "正在显示已保存方案，待核对历史数据版本。";
  else if (dynamic) reason = "";
  else if (trip.saved?.liveSegments && !dirty) reason = "已打开保存的车次，余票未刷新。";
  else if (!plan || plan.emptyReason || plan.legs.length !== nodes.length - 1) reason = "请采用完整行程后保存。";
  else if (legacy) reason = "已恢复旧版行程，可按出发日重新计算。";
  else if (mismatch) reason = "条件已变化，需重新计算后保存。";
  return { trip, reason, dirty, quiet: !trip.saved && !plan && !stale, stale, canRecalculate: Boolean(stale || legacy || mismatch || !context && plan || trip.saved?.liveSegments), source: { dataset: context?.dataset,
    route: nodes.length > 1 ? `${nodes[0].city.name} → ${nodes.at(-1).city.name}` : "未命名行程" } };
}

function selectedSnapshot() {
  const trip = trips.get(visibleTrip);
  if (trip.liveChoice && JSON.stringify(trip.liveChoice.body)===JSON.stringify(liveInput()))
    return {liveSelection:trip.liveChoice.id,conditions:conditions(),liveSegments:trip.liveChoice.segments,intent:"动态铁路行程"};
  const { planVersion, ...selected } = plan;
  return { conditions: conditions(), plan: selected, preference: trip.preference ?? sessionPreference,
    suggestedRegion: currentAiDraft().suggestion?.region,
    explanation: trip.explanation ?? `按换乘次数优先匹配，共换乘 ${plan.legs.reduce((sum, leg) => sum + leg.transfers, 0)} 次。`,
    intent: trip.intent ?? "路线规划" };
}

function restoreTrip(detail, existing) {
  invalidateAi();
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
    selectedTrain = appliedSuggestion = undefined;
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
      trip.saved = { ...detail.item, liveSegments:snapshot.liveSegments, conditions: request, preference, suggestedRegion, explanation, intent, dataset };
      trip.stale = detail.needsRecalculation;
      trip.seatType = request.seatType;
      trip.availableOnly = request.availableOnly;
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
  $("#saved-details").open = Boolean(trips.get(visibleTrip).saved?.liveSegments);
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
