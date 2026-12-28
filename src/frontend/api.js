/* 数据访问层：页面所有数据都经这里获取，组件不直接 fetch。
 *
 * 数据模式是显式开关，不再用“apiBase 是否为空”推断：
 *   - 默认 live：同源请求 /api/rail/**，失败如实返回错误，绝不静默回退夹具；
 *   - ?dev=1（或 config.dataMode="fixture"）：仅用于开发检查的合成夹具，页面必须标注。
 *
 * 错误统一归一化为 {code, message}：优先使用服务端 {"error":{"code","message"}}，
 * 网络/超时使用本地文案；不输出堆栈、连接串或 SQL。
 */

import config from "./config.js";
import {
  DATASET,
  SCENARIOS,
  candidatesForScenario,
  searchLocalPlaces,
} from "./fixtures.js";

export const ERROR_MESSAGES = {
  ACCOUNT_EXISTS: "账号已存在，请更换账号或返回登录",
  AUTH_REQUIRED: "请登录",
  INVALID_CREDENTIALS: "账号或密码错误",
  FORBIDDEN: "无法访问此内容",
  NOT_FOUND: "内容不存在或不可访问",
  PLAN_VERSION_CONFLICT: "行程已在其他窗口更新",
  ITINERARY_CONFLICT: "行程已在其他位置修改，请核对最新版本",
  REQUEST_CONFLICT: "该请求编号已用于其他操作",
  VALIDATION_FAILED: "请求参数不完整或格式不正确",
  UPSTREAM_QUOTA: "地点服务暂不可用",
  PLACE_SEARCH_NOT_CONFIGURED: "普通地点搜索尚未配置",
  PLACE_SEARCH_PERMISSION_DENIED: "高德地点查询权限不足",
  PLACE_SEARCH_QUOTA_EXCEEDED: "高德地点查询额度已用尽或受限",
  PLACE_SEARCH_RATE_LIMITED: "地点搜索过于频繁，请稍后重试",
  PLACE_SEARCH_TIMEOUT: "高德地点查询超时，请重试",
  PLACE_SEARCH_UNAVAILABLE: "高德地点搜索暂不可用",
  NETWORK_OFFLINE: "网络不可用，请检查本地服务是否已启动",
  REQUEST_TIMEOUT: "请求超时",
  RESULT_UNKNOWN: "正在核对保存结果",
  HISTORICAL_DATA_UNAVAILABLE: "历史数据暂不可用",
  GEOMETRY_UNAVAILABLE: "铁路轨迹暂不可用",
  AI_NOT_CONFIGURED: "旅行智能体尚未配置",
  AI_LOCAL_ONLY: "旅行智能体当前仅供本机访问",
  AI_BUSY: "旅行智能体正在处理其他请求，请稍后重试",
  AI_TIMEOUT: "AI 请求超时，请重试",
  AI_INVALID_RESPONSE: "AI 未返回完整有效的行程条件，请重试",
  AI_UNAVAILABLE: "AI 服务暂不可用",
  UNKNOWN_ERROR: "暂时无法完成，请重试",
  // MVP 只读接口（docs/design/mvp-contract.md §8）
  SAME_STATION: "出发站与到达站相同，请重新选择",
  DATE_OUTSIDE_COVERAGE: "日期超出可规划范围",
  SEGMENT_ORDER_INVALID: "所选区间与车次停站不匹配",
  DATASET_NOT_FOUND: "找不到指定的数据版本",
  STATION_NOT_FOUND: "找不到指定的车站",
  TRIP_NOT_FOUND: "找不到指定的车次",
  DATASET_NOT_ACTIVE: "该数据版本尚未激活",
  SERVICE_NOT_RUNNING: "所选服务日没有该车次的可用记录",
  DATASET_NOT_READY: "当前没有可用的数据版本",
  DATABASE_UNAVAILABLE: "数据库暂不可用",
  INTERNAL_ERROR: "服务内部错误，请稍后重试",
  NOT_IN_MVP: "该功能不在本轮 MVP 范围",
};

const HTTP_TO_CODE = {
  401: "AUTH_REQUIRED",
  403: "FORBIDDEN",
  404: "NOT_FOUND",
  409: "PLAN_VERSION_CONFLICT",
  422: "VALIDATION_FAILED",
  429: "UPSTREAM_QUOTA",
  500: "INTERNAL_ERROR",
  503: "DATABASE_UNAVAILABLE",
};

export function normalizeError(raw) {
  if (!raw || typeof raw !== "object") {
    return { code: "UNKNOWN_ERROR", message: ERROR_MESSAGES.UNKNOWN_ERROR };
  }
  const code = raw.code && ERROR_MESSAGES[raw.code] ? raw.code : HTTP_TO_CODE[raw.httpStatus] ?? "UNKNOWN_ERROR";
  return {
    code,
    message: typeof raw.message === "string" && raw.message.trim()
      ? raw.message
      : ERROR_MESSAGES[code] ?? ERROR_MESSAGES.UNKNOWN_ERROR,
  };
}

function sleep(ms) {
  return new Promise((resolve) => {
    window.setTimeout(resolve, ms);
  });
}

function deepClone(value) {
  return value === undefined ? value : structuredClone(value);
}

/* 迟到响应夹具：第一次查询延迟返回，用于验证旧响应不会覆盖新状态。 */
let delayedFirstCallPending = false;

/* ---------- 开发夹具（?dev=1）：仅界面检查，不是真实车次/几何证据 ---------- */

const FIXTURE_CONTEXT = {
  dataset: {
    version: "dev-fixture",
    sha256: "DEV-FIXTURE",
    sourceUrl: "https://example.invalid/dev-fixture",
    feedVersion: "dev",
    coverageStart: "2026-11-01",
    coverageEnd: "2027-02-02",
    importedAt: "2026-11-16T00:00:00Z",
    coordinateSystem: "WGS84",
    attribution: "开发夹具（?dev=1），不是真实数据",
    files: [],
    warnings: ["开发夹具：仅用于 ?dev=1 界面检查，不代表真实车次、时刻或几何。"],
  },
  defaultReferenceServiceDate: "2026-11-16",
  defaultMinimumTransferMinutes: 30,
  dateMode: "SELECTABLE_REFERENCE_SERVICE_DATE",
  timezone: "Asia/Shanghai",
  capabilities: { directOnly: true, fares: false, transfers: false, geometry: true },
  replayLabel: "历史回放 · 参考日期/版本",
};

const FIXTURE_STATIONS = [
  { stopId: "NKH", stopName: "南京南", longitude: 118.793052, latitude: 31.970797, coordinateSystem: "WGS84", locationType: 0 },
  { stopId: "AOH", stopName: "上海虹桥", longitude: 121.3201, latitude: 31.1945, coordinateSystem: "WGS84", locationType: 0 },
  { stopId: "VNP", stopName: "北京南", longitude: 116.3785, latitude: 39.8624, coordinateSystem: "WGS84", locationType: 0 },
  { stopId: "HBB", stopName: "哈尔滨", longitude: 126.6254, latitude: 45.76, coordinateSystem: "WGS84", locationType: 0 },
];

function fixtureStop(stopId, sequence, arrivalTime, departureTime, arrivalSeconds, departureSeconds, dayOffset) {
  const station = FIXTURE_STATIONS.find((item) => item.stopId === stopId);
  return {
    stopId,
    stopName: station?.stopName ?? stopId,
    stopSequence: sequence,
    arrivalTime,
    departureTime,
    arrivalSeconds,
    departureSeconds,
    arrivalDateTime: dayOffset ? "2026-11-17T02:06:00+08:00" : null,
    departureDateTime: null,
    arrivalDayOffset: dayOffset ? 1 : 0,
    departureDayOffset: 0,
  };
}

const FIXTURE_TRIP = {
  segmentId: "dev-G7179:1:3",
  tripId: "dev-G7179",
  trainName: "G7179（夹具）",
  serviceId: "dev-S75",
  shapeId: "dev-shape",
  boardSequence: 1,
  alightSequence: 3,
  from: fixtureStop("NKH", 1, "06:20:00", "06:20:00", 22800, 22800, 0),
  to: fixtureStop("AOH", 3, "07:49:00", "07:49:00", 28140, 28140, 0),
};

const FIXTURE_STOPS = [
  fixtureStop("NKH", 1, "06:20:00", "06:20:00", 22800, 22800, 0),
  fixtureStop("VNP", 2, "07:10:00", "07:12:00", 25800, 25920, 0),
  fixtureStop("AOH", 3, "07:49:00", "07:49:00", 28140, 28140, 0),
];

export function createApi({ live = false } = {}) {
  const apiBase = config.apiBase ?? "";
  const explicitMode = config.dataMode === "fixture" || config.dataMode === "live" ? config.dataMode : null;
  const devFixture = new URLSearchParams(location.search).get("dev") === "1";
  // ?dev=1 是显式的开发夹具开关，必须优先于配置的默认 live；真实模式仍是缺省。
  const mode = live ? "live" : devFixture ? "fixture" : (explicitMode ?? "live");
  const synthetic = mode === "fixture";
  let scenarioKey = "complete";

  function setScenario(key) {
    scenarioKey = key;
    delayedFirstCallPending = false;
  }

  function getScenario() {
    return SCENARIOS[scenarioKey] ?? SCENARIOS.complete;
  }

  async function request(path, options = {}) {
    const controller = new AbortController();
    const timeout = options.timeoutMs === null ? null
      : window.setTimeout(() => controller.abort("timeout"), options.timeoutMs ?? 10000);
    const signal = options.signal ? AbortSignal.any([controller.signal, options.signal]) : controller.signal;
    try {
      const response = await fetch(`${options.sameOrigin ? "" : apiBase}${path}`, {
        method: options.method ?? "GET",
        headers: {
          Accept: "application/json",
          ...(options.body ? { "Content-Type": "application/json" } : {}),
          ...(options.headers ?? {}),
        },
        body: options.body ? JSON.stringify(options.body) : undefined,
        credentials: "same-origin",
        signal,
      });
      const payload = await response.json().catch((error) => {
        if (!(error instanceof SyntaxError)) throw error;
        return null;
      });
      signal.throwIfAborted();
      const generation = response.headers?.get?.("X-RailFlow-Generation");
      if (!response.ok) {
        throw {
          generation,
          httpStatus: response.status,
          code: payload?.error?.code,
          message: payload?.error?.message,
        };
      }
      return generation ? { ok: true, data: payload, generation } : { ok: true, data: payload };
    } catch (error) {
      if (error && typeof error === "object" && "httpStatus" in error) {
        return { ok: false, error: normalizeError(error), httpStatus: error.httpStatus, offline: false,
          ...(error.generation ? { generation: error.generation } : {}) };
      }
      if (signal.aborted) {
        return { ok: false, error: normalizeError({ code: "REQUEST_TIMEOUT" }), offline: false };
      }
      return { ok: false, error: normalizeError({ code: "NETWORK_OFFLINE" }), offline: true };
    } finally {
      window.clearTimeout(timeout);
    }
  }

  /* ---------- MVP 只读接口 ---------- */

  function railFixture(data) {
    return { ok: true, data: { datasetVersion: FIXTURE_CONTEXT.dataset.version, ...data } };
  }

  function railQuery(path, datasetVersion, params, signal) {
    const query = new URLSearchParams({ datasetVersion: datasetVersion ?? "", ...params });
    return request(`/api/rail/${path}?${query}`, { signal });
  }

  async function loadContext() {
    if (synthetic) {
      await sleep(80);
      return { ok: true, data: { ...deepClone(FIXTURE_CONTEXT), synthetic: true } };
    }
    const response = await request("/api/rail/context");
    if (!response.ok) return response;
    return { ok: true, data: { ...response.data, synthetic: false } };
  }

  async function searchStations({ datasetVersion, q, offset = 0, limit = 20 }) {
    if (synthetic) {
      await sleep(120);
      const needle = String(q ?? "").trim().toLowerCase();
      const items = FIXTURE_STATIONS.filter(
        (station) => !needle || station.stopName.toLowerCase().includes(needle)
          || station.stopId.toLowerCase().includes(needle)
      );
      return railFixture({
        items: deepClone(items),
        total: items.length,
        offset,
        limit,
        hasMore: false,
      });
    }
    return railQuery("stations", datasetVersion, {
      q: q ?? "",
      offset: String(offset),
      limit: String(limit),
    });
  }

  async function searchTrips({ datasetVersion, fromStopId, toStopId, referenceServiceDate }) {
    if (synthetic) {
      await sleep(200);
      const match = fromStopId === "NKH" && toStopId === "AOH";
      return railFixture({
        referenceServiceDate,
        fromStopId,
        toStopId,
        items: match ? [deepClone(FIXTURE_TRIP)] : [],
        total: match ? 1 : 0,
        emptyReason: match ? null : "NO_DIRECT_TRIP",
        replayLabel: FIXTURE_CONTEXT.replayLabel,
      });
    }
    return railQuery("trips", datasetVersion, {
      fromStopId: fromStopId ?? "",
      toStopId: toStopId ?? "",
      referenceServiceDate: referenceServiceDate ?? "",
    });
  }

  async function loadTripStops({ datasetVersion, tripId, referenceServiceDate }, signal) {
    if (synthetic) {
      await sleep(160);
      if (tripId !== FIXTURE_TRIP.tripId) {
        return { ok: false, error: normalizeError({ code: "TRIP_NOT_FOUND" }) };
      }
      return railFixture({
        referenceServiceDate,
        tripId,
        trainName: FIXTURE_TRIP.trainName,
        serviceId: FIXTURE_TRIP.serviceId,
        shapeId: FIXTURE_TRIP.shapeId,
        stops: deepClone(FIXTURE_STOPS),
      });
    }
    return railQuery(`trips/${encodeURIComponent(tripId)}/stops`, datasetVersion, {
      referenceServiceDate: referenceServiceDate ?? "",
    }, signal);
  }

  async function loadGeometry({
    datasetVersion, tripId, referenceServiceDate, fromStopId, toStopId, boardSequence, alightSequence,
  }, signal) {
    if (synthetic) {
      await sleep(180);
      return railFixture({
        referenceServiceDate,
        tripId,
        shapeId: FIXTURE_TRIP.shapeId,
        fromStopId,
        toStopId,
        boardSequence,
        alightSequence,
        coordinateSystem: "WGS84",
        status: "READY",
        reason: null,
        points: [
          [118.793052, 31.970797],
          [119.4, 31.8],
          [120.3, 31.5],
          [121.3201, 31.1945],
        ],
        accuracy: "APPROXIMATE",
        method: "ORDERED_PROJECTION_200M_V1",
        fromDistanceMeters: 61.1,
        toDistanceMeters: 112.7,
        source: "开发夹具（?dev=1），不是真实轨迹",
      });
    }
    return railQuery(`trips/${encodeURIComponent(tripId)}/geometry`, datasetVersion, {
      referenceServiceDate: referenceServiceDate ?? "",
      fromStopId: fromStopId ?? "",
      toStopId: toStopId ?? "",
      boardSequence: String(boardSequence),
      alightSequence: String(alightSequence),
    }, signal);
  }

  /* ---------- 旧多城市/规划/AI 适配器（后置功能，页面不再挂载） ---------- */

  function legacyUnavailable() {
    return { ok: false, error: normalizeError({ code: "NOT_IN_MVP" }) };
  }

  function fixtureDelay() {
    const scenario = getScenario();
    if (scenario.delayMode === "never") return 60000;
    if (scenario.delayMode === "first") {
      if (!delayedFirstCallPending) {
        delayedFirstCallPending = true;
        return 2600;
      }
      return 220;
    }
    if (scenarioKey === "complete" || scenarioKey === "delayed") return 450;
    if (scenarioKey === "error") return 240;
    return 260;
  }

  function buildEmptyReason(plan) {
    const nodes = plan?.nodes ?? [];
    const legs = [];
    for (let index = 0; index < nodes.length - 1; index += 1) {
      legs.push({
        index,
        from: nodes[index].cityName,
        to: nodes[index + 1].cityName,
        fromStation: nodes[index].departureStationName ?? nodes[index].stationName,
        toStation: nodes[index + 1].arrivalStationName ?? nodes[index + 1].stationName,
        date: plan.startDate,
        message: "该日期与车站组合在示例数据中没有匹配车次",
        synthetic: true,
      });
    }
    return {
      title: "无可行车次",
      legs,
      hint: "可修改日期、车站或城市顺序后重新查询",
      synthetic: true,
    };
  }

  async function loadDataset() {
    if (!synthetic) return legacyUnavailable();
    await sleep(120);
    return { ok: true, data: deepClone(DATASET) };
  }

  async function searchPlaces(query) {
    if (!query || !query.trim()) return { ok: true, items: [] };
    if (!synthetic) return legacyUnavailable();
    await sleep(140);
    return { ok: true, items: searchLocalPlaces(query) };
  }

  async function queryPlans(request_) {
    if (!synthetic) return legacyUnavailable();
    const { plan } = request_;
    const scenario = getScenario();
    await sleep(fixtureDelay());

    if (scenario.errorCode) {
      return { ok: false, error: normalizeError({ code: scenario.errorCode }) };
    }
    if (scenario.emptyReason) {
      return {
        ok: true,
        data: {
          status: "empty",
          reason: deepClone(buildEmptyReason(plan)),
          datasetVersion: DATASET.version,
        },
      };
    }
    const items = deepClone(candidatesForScenario(scenarioKey));
    return {
      ok: true,
      data: {
        status: "ready",
        items,
        datasetVersion: DATASET.version,
      },
    };
  }

  async function sendAiMessage() {
    if (!synthetic) return legacyUnavailable();
    await sleep(600);
    return { ok: false, error: normalizeError({ code: "AI_UNAVAILABLE" }) };
  }

  return {
    mode,
    synthetic,
    authSession: () => request("/api/auth/session", { sameOrigin: true }),
    itineraries: (owner, path = "", body) => request(`/api/itineraries${path}`, {
      sameOrigin: true, headers: { "X-RailFlow-Account": owner },
      method: body ? "POST" : "GET", body, timeoutMs: body ? 30000 : 10000,
    }),
    authRegister: (account, password) => request("/api/auth/register", {
      sameOrigin: true, method: "POST", body: { account, password },
    }),
    authLogin: (account, password) => request("/api/auth/login", {
      sameOrigin: true, method: "POST", body: { account, password },
    }),
    authLogout: () => request("/api/auth/logout", { sameOrigin: true, method: "POST" }),
    setScenario,
    loadContext,
    searchStations,
    searchTrips,
    loadTripStops,
    loadGeometry,
    replayCities: (datasetVersion) => request(`/api/replay/cities?${new URLSearchParams({ datasetVersion })}`),
    replayStations: (datasetVersion) => request(`/api/replay/stations?${new URLSearchParams({ datasetVersion })}`),
    replayCity: (datasetVersion, cityId) => request(`/api/replay/cities/${encodeURIComponent(cityId)}?${new URLSearchParams({ datasetVersion })}`),
    replayLocations: (datasetVersion, q, offset, signal) => request(`/api/replay/locations?${new URLSearchParams({ datasetVersion, q, offset, limit: 10 })}`, { signal }),
    placeDetail: (poiId, signal) => request(`/api/places/detail?${new URLSearchParams({ poiId })}`, { signal }),
    searchAmapPlaces: (q, signal) => request(`/api/places?${new URLSearchParams({ q })}`, { signal }),
    attractions: (params, signal) => request(`/api/places/attractions?${new URLSearchParams(params)}`, { signal }),
    attractionTurn: (body, signal) => request("/api/ai/attraction-turn", { method: "POST", body, signal, timeoutMs: 18000 }),
    replayPlan: (body, signal) => request("/api/replay/plans", { method: "POST", body, signal }),
    replayCandidates: (body, signal, rank) => request("/api/replay/plans?candidates=true" + (rank ? `&rank=${encodeURIComponent(rank)}` : ""), { method: "POST", body, signal, timeoutMs: 30000 }),
    aiIntent: (body, signal) => request("/api/ai/intent", { method: "POST", body, signal, timeoutMs: 24000 }),
    aiQuestion: (body, signal) => request("/api/ai/question", { method: "POST", body, signal, timeoutMs: 24000 }),
    aiRailTurn: (body, signal) => request(body.turn ? "/api/ai/rail-turn/live" : "/api/ai/rail-turn", { method: "POST", body, signal, timeoutMs: null }),
    cancelAiRailTurn: (id, reason) => request(
      "/api/ai/rail-turn/" + encodeURIComponent(id) + "?" + new URLSearchParams({ reason }), { method: "DELETE" }),
    // 后置功能保留的旧入口（页面不再挂载）
    loadDataset,
    searchPlaces,
    queryPlans,
    sendAiMessage,
    favorites: (owner) => favoriteRequests(request, owner),
  };
}

export function errorText(error) {
  return error?.message ?? ERROR_MESSAGES.UNKNOWN_ERROR;
}

// Session determines ownership. The header guards against a different account in another tab.
function favoriteRequests(request, owner) {
  const send = (suffix, signal, method = "GET", body) =>
    request("/api/me/attraction-favorites" + suffix, {
      sameOrigin: true, headers: { "X-RailFlow-Account": String(owner) }, signal, method, body,
    });
  return {
    status: (ids, signal) => send("/status?" + new URLSearchParams(ids.map(id => ["poiId", id])), signal),
    list: (cityId, cursor, signal) => {
      const query = new URLSearchParams({ limit: 10 });
      if (cityId) query.set("cityId", cityId);
      if (cursor) query.set("cursor", cursor);
      return send("?" + query, signal);
    },
    detail: (poiId, signal) => send("/" + encodeURIComponent(poiId) + "/detail", signal),
    set: (poiId, cityId, add, signal) => send("/" + encodeURIComponent(poiId), signal,
      add ? "PUT" : "DELETE", add ? { cityId } : undefined),
  };
}
