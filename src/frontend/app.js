/* RailFlow 启动入口：创建 store、接入 api、挂载搜索/面板/地图，并绑定全部界面操作。
 * 这里只做编排：状态转移进 store，数据经 api.js，地图经 map.js 适配器。
 */

import config from "./config.js";
import { createApi } from "./api.js";
import {
  CITIES,
  SCENARIOS,
  STATIONS,
  buildPlanForScenario,
  stationsOfCity,
} from "./fixtures.js";
import { createSearch } from "./search.js";
import { createPanel } from "./panel.js";
import { initMapController, buildOverlayView } from "./map.js";
import { dispatch, getState, subscribe, validatePlan } from "./store.js";
import {
  createButton,
  el,
  formatClock,
  openMenu,
  openModal,
  renderComponentGallery,
  showToast,
} from "./ui.js";
import { getDraft, listDrafts, removeDraft, saveDraft } from "./drafts.js";

const $ = (selector, root = document) => root.querySelector(selector);
const params = new URLSearchParams(location.search);
const devEnabled = params.get("dev") === "1";
const forceMapMode = params.get("map");
const simulateMapFailure = params.get("mapfail") === "1";

const api = createApi();
const places = {
  stationById: new Map(STATIONS.map((station) => [station.id, station])),
  cityById: new Map(CITIES.map((city) => [city.id, city])),
};

const app = $("#app");
const panelEl = $("#workspace-panel");
const panelHead = $("#panel-head");
const panelBody = $("#panel-body");
const panelFoot = $("#panel-foot");
const searchRoot = $("#search-root");
const saveButton = $("#save-button");
const saveLabel = $("#save-label");
const syntheticBadge = $("#synthetic-badge");
const viewButton = $("#view-button");
const viewLabel = $("#view-label");
const edgeTab = $("#ai-edge-tab");
const mapCanvas = $("#map-canvas");
const mapSource = $("#map-source");
const mapStatus = $("#map-status");

let mapController = null;
let lastMapKey = "";
let lastFitKey = "";
let renderedOnce = false;

/* ---------- 派生小工具（只做展示与校验，不做铁路业务推导） ---------- */

function makeNodeFromPlace(place) {
  const isStation = place.type === "station";
  const city = isStation ? places.cityById.get(place.cityId) : places.cityById.get(place.id);
  if (!city) return null;
  const station = isStation ? places.stationById.get(place.id) : stationsOfCity(city.id)[0] ?? null;
  const nodeId = `node-${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 6)}`;
  return {
    nodeId,
    cityId: city.id,
    cityName: city.name,
    province: city.province,
    coordinate: city.coordinate,
    stationId: station?.id ?? null,
    stationName: station?.name ?? "待匹配",
    arrivalStationId: station?.id ?? null,
    arrivalStationName: station?.name ?? null,
    departureStationId: station?.id ?? null,
    departureStationName: station?.name ?? null,
    stayDays: 1,
    matchSource: isStation ? "manual" : "auto",
    synthetic: true,
  };
}

/* ---------- 操作 ---------- */

const actions = {
  stationsOfCity,
  setView(view) {
    if (view === "trips") {
      actions.openTrips();
      return;
    }
    dispatch({ type: "UI_SET_VIEW", view });
  },
  setDrawer(drawer) {
    dispatch({ type: "UI_SET_DRAWER", drawer });
  },
  setViewMode(mode) {
    dispatch({ type: "UI_SET_VIEW_MODE", mode });
    if (mode === "全国") mapController?.fitCountry();
    else mapController?.fit(computeMapPadding());
  },
  setCollapsed(collapsed) {
    dispatch({ type: "UI_SET_PANEL_COLLAPSED", collapsed });
    syncShell(getState());
    if (!collapsed) {
      dispatch({ type: "UI_SET_VIEW", view: "ai" });
      requestAnimationFrame(() => document.getElementById("tab-ai")?.focus({ preventScroll: true }));
    } else {
      requestAnimationFrame(() => edgeTab.focus({ preventScroll: true }));
    }
  },
  focusSearch() {
    searchComponent.focus();
  },
  addPlace(place) {
    const node = makeNodeFromPlace(place);
    if (!node) {
      showToast("无法加入该地点", { tone: "error" });
      return;
    }
    dispatch({ type: "PLAN_ADD_NODE", node });
    if (getState().ui.view !== "route") {
      dispatch({ type: "UI_SET_VIEW", view: "route" });
    }
    if (window.matchMedia("(max-width: 767px)").matches) {
      const drawer = getState().ui.drawer;
      if (drawer === "collapsed") dispatch({ type: "UI_SET_DRAWER", drawer: "half" });
    }
    showToast(`已加入 ${node.cityName}${place.type === "station" ? ` · ${node.stationName}` : ""}`, { duration: 2200 });
  },
  setDate(date) {
    dispatch({ type: "PLAN_SET_DATE", date });
  },
  selectNode(nodeId) {
    dispatch({ type: "PLAN_SELECT_NODE", nodeId });
  },
  updateNode(nodeId, patch) {
    dispatch({ type: "PLAN_UPDATE_NODE", nodeId, patch });
  },
  changeStay(nodeId, delta) {
    const node = getState().plan.nodes.find((item) => item.nodeId === nodeId);
    if (!node) return;
    const current = Number.isInteger(node.stayDays) ? node.stayDays : 1;
    const next = Math.max(1, Math.min(99, current + delta));
    dispatch({ type: "PLAN_UPDATE_NODE", nodeId, patch: { stayDays: next } });
  },
  updateStay(nodeId, rawValue) {
    const value = rawValue === "" ? null : Number(rawValue);
    dispatch({ type: "PLAN_UPDATE_NODE", nodeId, patch: { stayDays: value } });
  },
  moveNode(nodeId, direction) {
    dispatch({ type: "PLAN_MOVE_NODE", nodeId, direction });
  },
  removeNode(nodeId) {
    dispatch({ type: "PLAN_REMOVE_NODE", nodeId });
  },
  async loadDataset() {
    dispatch({ type: "DATASET_LOADING" });
    const response = await api.loadDataset();
    if (response.ok) {
      dispatch({ type: "DATASET_READY", dataset: response.data });
      const state = getState();
      if (!state.plan.startDate && response.data.defaultDate) {
        dispatch({ type: "PLAN_SET_DATE", date: response.data.defaultDate });
      }
      if (response.data.synthetic) {
        syntheticBadge.hidden = false;
      }
      updateMapSource(getState());
    } else {
      dispatch({ type: "DATASET_ERROR", error: response.error });
    }
  },
  async query() {
    const state = getState();
    const validation = validatePlan(state.plan, state.dataset.data);
    if (!validation.valid) return;
    const requestId = state.requests.planning + 1;
    const revision = state.plan.revision;
    dispatch({
      type: "RESULTS_LOADING",
      requestId,
      forRevision: revision,
      queryDate: state.plan.startDate,
      datasetVersion: state.dataset.data?.version,
    });
    const response = await api.queryPlans({ plan: state.plan, revision });
    if (!response.ok) {
      dispatch({ type: "RESULTS_ERROR", requestId, forRevision: revision, error: response.error });
      return;
    }
    if (response.data.status === "empty") {
      dispatch({ type: "RESULTS_EMPTY", requestId, forRevision: revision, reason: response.data.reason });
      return;
    }
    dispatch({
      type: "RESULTS_READY",
      requestId,
      forRevision: revision,
      items: response.data.items ?? [],
      datasetVersion: response.data.datasetVersion,
    });
  },
  selectCandidate(candidateId) {
    dispatch({ type: "SELECT_CANDIDATE", candidateId });
  },
  selectLegDetail(legId) {
    dispatch({ type: "SELECT_LEG_DETAIL", legId });
  },
  toggleCompare(candidateId) {
    const results = getState().results;
    if (!results.compareIds.includes(candidateId) && results.compareIds.length >= 3) {
      showToast("最多比较 3 个方案");
      return;
    }
    dispatch({ type: "TOGGLE_COMPARE", candidateId });
  },
  clearCompare() {
    const ids = getState().results.compareIds;
    for (const id of ids) dispatch({ type: "TOGGLE_COMPARE", candidateId: id });
  },
  setCompareActive(active) {
    dispatch({ type: "SET_COMPARE_ACTIVE", active });
  },
  setShowAll(showAll) {
    dispatch({ type: "SET_SHOW_ALL", showAll });
  },
  savePlan() {
    const state = getState();
    if (!state.plan.nodes.length) return;
    const requestId = state.requests.save + 1;
    const revision = state.plan.revision;
    dispatch({ type: "SAVE_REQUEST", requestId });
    const result = saveDraft({
      nodes: state.plan.nodes,
      startDate: state.plan.startDate,
      draftId: state.ui.save.draftId,
    });
    if (!result.ok) {
      dispatch({ type: "SAVE_ERROR", requestId, error: result.error });
      showToast(result.error.message, { tone: "error" });
      return;
    }
    dispatch({
      type: "SAVE_SUCCESS",
      requestId,
      revision,
      draftId: result.draft.draftId,
      savedAt: formatClock(result.draft.updatedAt),
    });
    showToast("已保存到本机");
  },
  openTrips() {
    dispatch({ type: "UI_SET_VIEW", view: "trips" });
    dispatch({ type: "UI_SET_DRAWER", drawer: "expanded" });
    dispatch({ type: "TRIPS_LOADING" });
    dispatch({ type: "TRIPS_LOADED", items: listDrafts() });
  },
  openDraft(draftId) {
    const draft = getDraft(draftId);
    if (!draft) {
      showToast("行程不存在或已丢弃", { tone: "error" });
      dispatch({ type: "TRIPS_LOADED", items: listDrafts() });
      return;
    }
    dispatch({
      type: "PLAN_REPLACE",
      plan: { nodes: draft.plan.nodes, startDate: draft.plan.startDate },
      draftId: draft.draftId,
      savedAt: formatClock(draft.updatedAt),
    });
    dispatch({ type: "UI_SET_VIEW", view: "route" });
    showToast("已打开本机草稿");
    requestAnimationFrame(() => mapController?.fit(computeMapPadding()));
  },
  discardDraft(draftId) {
    const result = removeDraft(draftId);
    if (!result.ok) {
      showToast(result.error.message, { tone: "error" });
      return;
    }
    dispatch({ type: "TRIPS_LOADED", items: listDrafts() });
    showToast("已丢弃行程");
  },
  newTrip() {
    dispatch({ type: "PLAN_REPLACE", plan: { nodes: [], startDate: getState().dataset.data?.defaultDate ?? "" } });
    dispatch({ type: "UI_SET_VIEW", view: "route" });
    requestAnimationFrame(() => searchComponent.focus());
  },
  async aiSend(text) {
    const state = getState();
    const requestId = state.requests.ai + 1;
    dispatch({
      type: "AI_SUBMIT",
      text,
      requestId,
      messageId: `msg-${requestId}-user`,
    });
    const response = await api.sendAiMessage(text);
    if (!response.ok) {
      dispatch({ type: "AI_FAILED", requestId, error: response.error });
      return;
    }
    dispatch({ type: "AI_SUCCESS", requestId, text: response.data?.text ?? "", synthetic: true });
  },
  async aiRetry() {
    const state = getState();
    const failed = [...state.ui.ai.messages].reverse().find((message) => message.status === "failed");
    if (!failed) return;
    const userMessage = state.ui.ai.messages.find((message) => message.requestId === failed.requestId && message.role === "user");
    const text = userMessage?.text ?? state.ui.ai.lastInput;
    if (!text) return;
    const requestId = state.requests.ai + 1;
    dispatch({ type: "AI_RETRY", requestId, previousRequestId: failed.requestId, text });
    const response = await api.sendAiMessage(text);
    if (!response.ok) {
      dispatch({ type: "AI_FAILED", requestId, error: response.error });
      return;
    }
    dispatch({ type: "AI_SUCCESS", requestId, text: response.data?.text ?? "", synthetic: true });
  },
};

/* ---------- 组件实例 ---------- */

const searchComponent = createSearch({
  root: searchRoot,
  api,
  dispatch,
  getState,
  onSelectPlace: (place) => actions.addPlace(place),
  onError: (error) => console.info("[search]", error?.message),
});

const panelComponent = createPanel({
  headEl: panelHead,
  bodyEl: panelBody,
  footEl: panelFoot,
  dispatch,
  getState,
  actions,
});

/* ---------- 外壳同步 ---------- */

function syncShell(state) {
  panelEl.dataset.view = state.ui.view;
  panelEl.dataset.drawer = state.ui.drawer;
  panelEl.dataset.collapsed = String(state.ui.panelCollapsed);
  app.dataset.drawer = state.ui.drawer;
  app.dataset.view = state.ui.view;
  panelEl.inert = state.ui.panelCollapsed;
  edgeTab.hidden = !state.ui.panelCollapsed;
  viewLabel.textContent = state.ui.viewMode;
  syntheticBadge.hidden = !state.dataset.data?.synthetic;

  const save = state.ui.save;
  const saving = save.status === "saving";
  saveButton.disabled = state.plan.nodes.length === 0 || saving;
  if (saving) {
    saveLabel.textContent = "保存中";
  } else if (save.status === "saved" && save.savedRevision === state.plan.revision) {
    saveLabel.textContent = "已保存";
  } else if (save.status === "error") {
    saveLabel.textContent = "保存失败";
  } else {
    saveLabel.textContent = "保存";
  }
  saveButton.dataset.state = save.status;
  saveButton.setAttribute(
    "aria-label",
    state.plan.nodes.length ? `保存行程${save.status === "saved" ? "（已保存）" : ""}` : "保存行程（暂无可保存内容）"
  );

  if (state.ui.view !== "trips") {
    const tab = document.getElementById(`tab-${state.ui.view}`);
    for (const name of ["route", "ai"]) {
      const node = document.getElementById(`tab-${name}`);
      if (node) {
        node.setAttribute("aria-selected", String(state.ui.view === name));
        node.tabIndex = state.ui.view === name ? 0 : -1;
      }
    }
    if (tab) tab.setAttribute("aria-selected", "true");
  }
}

function updateMapSource(state) {
  if (!mapSource) return;
  const base = mapController?.adapterName === "amap" ? "© 高德地图" : "底图未加载 · 经纬度等距投影（未接入底图服务）";
  const synthetic = state.dataset.data?.synthetic ? " · 示例数据" : "";
  mapSource.textContent = `${base}${synthetic}`;
}

function computeMapPadding() {
  const isMobile = window.matchMedia("(max-width: 767px)").matches;
  const state = getState();
  if (isMobile) {
    const drawer = state.ui.drawer;
    const bottom = drawer === "expanded" ? 48 : Math.round(window.innerHeight * (drawer === "collapsed" ? 0.1 : 0.5)) + 32;
    return { top: 84, left: 12, right: 12, bottom: Math.min(260, bottom) };
  }
  const rect = panelEl.getBoundingClientRect();
  const panelVisible = !state.ui.panelCollapsed && rect.width > 0;
  return {
    left: panelVisible ? Math.round(rect.right) + 24 : 48,
    top: 112,
    right: 88,
    bottom: 64,
  };
}

function renderMap(state) {
  if (!mapController) return;
  const key = JSON.stringify([
    state.dataset.status,
    state.plan.revision,
    state.plan.nodes.map((node) => [node.nodeId, node.departureStationId, node.arrivalStationId, node.stayDays]),
    state.results.status,
    state.results.selectedId,
    state.results.detailsLegId,
    state.results.items.map((item) => item.candidateId),
  ]);
  if (key !== lastMapKey) {
    lastMapKey = key;
    mapController.render(
      buildOverlayView({
        plan: state.plan,
        results: state.results,
        dataset: state.dataset.data,
        places,
      })
    );
  }
  if (state.results.status === "ready" && state.results.items.length) {
    const fitKey = `fit:${state.results.forRevision}:${state.results.items.length}`;
    if (fitKey !== lastFitKey) {
      lastFitKey = fitKey;
      requestAnimationFrame(() => {
        mapController?.fit(computeMapPadding());
      });
    }
  }
}

function render(state, previous, action) {
  syncShell(state);
  const searchOnly = action?.type?.startsWith("SEARCH_");
  if (!searchOnly) panelComponent.render(state);
  searchComponent.render();
  renderMap(state);
  updateMapSource(state);
  renderedOnce = true;
}

/* ---------- 顶栏与视图操作 ---------- */

function openViewMenu() {
  const state = getState();
  openMenu(viewButton, [
    { label: "全国", checked: state.ui.viewMode === "全国", onSelect: () => actions.setViewMode("全国") },
    { label: "当前城市", checked: state.ui.viewMode === "当前城市", onSelect: () => actions.setViewMode("当前城市") },
  ]);
}

function openMobileMenu() {
  const state = getState();
  openMenu($("#mobile-more"), [
    { heading: "视野" },
    { label: "全国", checked: state.ui.viewMode === "全国", onSelect: () => actions.setViewMode("全国") },
    { label: "当前城市", checked: state.ui.viewMode === "当前城市", onSelect: () => actions.setViewMode("当前城市") },
    { separator: true },
    { label: "AI 助手", onSelect: () => actions.setView("ai") },
    { label: "我的行程", onSelect: () => actions.openTrips() },
    { label: "保存行程", onSelect: () => actions.savePlan() },
  ]);
}

function bindShellEvents() {
  $('[data-top-action="ai"]').addEventListener("click", () => {
    dispatch({ type: "UI_SET_PANEL_COLLAPSED", collapsed: false });
    dispatch({ type: "UI_SET_VIEW", view: "ai" });
    syncShell(getState());
    requestAnimationFrame(() => document.getElementById("tab-ai")?.focus({ preventScroll: true }));
  });
  $('[data-top-action="trips"]').addEventListener("click", () => actions.openTrips());
  saveButton.addEventListener("click", () => actions.savePlan());
  viewButton.addEventListener("click", openViewMenu);
  $("#mobile-more").addEventListener("click", openMobileMenu);
  edgeTab.addEventListener("click", () => actions.setCollapsed(false));

  for (const button of document.querySelectorAll("[data-map-action]")) {
    button.addEventListener("click", () => {
      const action = button.dataset.mapAction;
      if (action === "fit") mapController?.fit(computeMapPadding());
      if (action === "zoom-in") mapController?.zoomIn();
      if (action === "zoom-out") mapController?.zoomOut();
    });
  }

  window.addEventListener("resize", () => {
    mapController?.resize();
    panelComponent.render(getState());
  });
}

async function setupMap() {
  // 地图 SDK 在后台加载：搜索与面板先可用，底图加载慢或失败不阻塞组线。
  const mapCallbacks = {
    onLineClick(candidateId) {
      if (candidateId) dispatch({ type: "SELECT_CANDIDATE", candidateId });
    },
    onMarkerClick(nodeId) {
      if (!nodeId) return;
      dispatch({ type: "UI_SET_VIEW", view: "route" });
      dispatch({ type: "PLAN_SELECT_NODE", nodeId });
      const drawer = getState().ui.drawer;
      if (window.matchMedia("(max-width: 767px)").matches && drawer === "collapsed") {
        dispatch({ type: "UI_SET_DRAWER", drawer: "half" });
      }
    },
    onState({ status, notice }) {
      dispatch({ type: "MAP_SET_STATE", status, notice, adapter: mapController?.adapterName ?? "offline" });
    },
  };

  mapController = await initMapController({
    container: mapCanvas,
    sourceEl: mapSource,
    noticeEl: mapStatus,
    config,
    forceMode: forceMapMode,
    simulateFailure: simulateMapFailure,
    callbacks: mapCallbacks,
  });
  updateMapSource(getState());
  lastMapKey = "";
  renderMap(getState());
  const state = getState();
  if (state.plan.nodes.length) mapController.fit(computeMapPadding());
  app.dataset.mapReady = "true";
}

/* ---------- 开发入口（?dev=1） ---------- */

function renderDevBar() {
  if (!devEnabled) return;
  const root = $("#dev-root");
  root.hidden = false;
  const scenarioRow = el("div", { class: "dev-row" });
  scenarioRow.append(el("span", { class: "dev-label", text: "场景" }));
  const buttons = new Map();
  for (const [key, scenario] of Object.entries(SCENARIOS)) {
    const button = createButton({
      variant: "secondary",
      label: scenario.label,
      onClick: () => applyScenario(key),
    });
    button.classList.add("dev-button");
    button.setAttribute("aria-pressed", "false");
    buttons.set(key, button);
    scenarioRow.append(button);
  }
  const galleryButton = createButton({ variant: "secondary", label: "组件检查", onClick: openGallery });
  galleryButton.classList.add("dev-button");
  scenarioRow.append(galleryButton);
  root.append(scenarioRow);

  const mapRow = el("div", { class: "dev-row" });
  mapRow.append(el("span", { class: "dev-label", text: "地图" }));
  const mapOptions = [
    ["高德底图", "amap"],
    ["离线画布", "offline"],
    ["模拟底图失败", "fail"],
  ];
  for (const [label, value] of mapOptions) {
    const button = createButton({
      variant: "secondary",
      label,
      onClick: () => {
        const next = new URLSearchParams(location.search);
        next.set("dev", "1");
        if (value === "fail") {
          next.set("map", "amap");
          next.set("mapfail", "1");
        } else {
          next.set("map", value);
          next.delete("mapfail");
        }
        location.search = next.toString();
      },
    });
    button.classList.add("dev-button");
    mapRow.append(button);
  }
  root.append(mapRow);

  const resultRow = el("div", { class: "dev-row" });
  resultRow.append(el("span", { class: "dev-label", text: "状态" }), el("span", { class: "dev-result", attrs: { id: "dev-status" }, text: "就绪" }));
  root.append(resultRow);

  function markScenario(key) {
    for (const [name, button] of buttons) button.setAttribute("aria-pressed", String(name === key));
  }

  async function applyScenario(key) {
    markScenario(key);
    api.setScenario(key);
    dispatch({ type: "DEV_SET_SCENARIO", scenario: key });
    dispatch({ type: "PLAN_REPLACE", plan: buildPlanForScenario(key) });
    dispatch({ type: "UI_SET_PANEL_COLLAPSED", collapsed: false });
    dispatch({ type: "UI_SET_VIEW", view: "route" });
    $("#dev-status").textContent = `场景：${SCENARIOS[key]?.label ?? key}`;
    requestAnimationFrame(() => mapController?.fit(computeMapPadding()));
    if (key === "empty") return;
    await new Promise((resolve) => window.setTimeout(resolve, 40));
    actions.query();
  }

  function openGallery() {
    const body = el("div", { class: "component-gallery" });
    openModal({
      title: "组件检查",
      description: "仅开发检查页（?dev=1），产品页面不显示。",
      body,
      size: "wide",
      actions: [{ label: "关闭", variant: "secondary" }],
    });
    renderComponentGallery(body);
  }

  const bootScenario = params.get("scenario");
  return { applyScenario, markScenario, bootScenario };
}

/* ---------- 启动 ---------- */

subscribe((state, previous, action) => render(state, previous, action));

bindShellEvents();
const mapSetup = setupMap();
const dev = renderDevBar();
syncShell(getState());
panelComponent.render(getState());
searchComponent.render();

await actions.loadDataset();
render(getState(), null, { type: "BOOTSTRAP" });
if (dev) {
  dev.markScenario("empty");
  if (dev.bootScenario && SCENARIOS[dev.bootScenario]) {
    await dev.applyScenario(dev.bootScenario);
  } else {
    api.setScenario("empty");
  }
}

app.dataset.booted = "true";
app.dataset.apiMode = api.mode;

await mapSetup;
