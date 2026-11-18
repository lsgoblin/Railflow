/* 数据访问层：页面所有数据都经这里获取。
 * 没有后端时使用 fixtures.js（每条数据 synthetic: true）；组件不直接 fetch。
 * 错误统一归一化为 {code, message}，message 为中文文案，组件只消费这两个字段。
 */

import config from "./config.js";
import {
  DATASET,
  SCENARIOS,
  candidatesForScenario,
  searchLocalPlaces,
} from "./fixtures.js";

export const ERROR_MESSAGES = {
  INVALID_CREDENTIALS: "账号或密码错误",
  AUTH_REQUIRED: "请登录",
  FORBIDDEN: "无法访问此内容",
  NOT_FOUND: "内容不存在或不可访问",
  PLAN_VERSION_CONFLICT: "行程已在其他窗口更新",
  VALIDATION_FAILED: "请检查输入",
  UPSTREAM_QUOTA: "地点服务暂不可用",
  NETWORK_OFFLINE: "离线",
  REQUEST_TIMEOUT: "请求超时",
  RESULT_UNKNOWN: "正在核对保存结果",
  HISTORICAL_DATA_UNAVAILABLE: "历史数据暂不可用",
  GEOMETRY_UNAVAILABLE: "铁路轨迹暂不可用",
  AI_UNAVAILABLE: "AI 服务未接入",
  UNKNOWN_ERROR: "暂时无法完成，请重试",
};

const HTTP_TO_CODE = {
  401: "AUTH_REQUIRED",
  403: "FORBIDDEN",
  404: "NOT_FOUND",
  409: "PLAN_VERSION_CONFLICT",
  422: "VALIDATION_FAILED",
  429: "UPSTREAM_QUOTA",
};

export function normalizeError(raw) {
  if (!raw || typeof raw !== "object") {
    return { code: "UNKNOWN_ERROR", message: ERROR_MESSAGES.UNKNOWN_ERROR };
  }
  const code = raw.code && ERROR_MESSAGES[raw.code] ? raw.code : HTTP_TO_CODE[raw.httpStatus] ?? "UNKNOWN_ERROR";
  return { code, message: ERROR_MESSAGES[code] ?? ERROR_MESSAGES.UNKNOWN_ERROR };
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

export function createApi() {
  const apiBase = config.apiBase ?? "";
  const mode = apiBase ? "live" : "fixture";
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
    const timeout = window.setTimeout(() => controller.abort("timeout"), options.timeoutMs ?? 8000);
    try {
      const response = await fetch(`${apiBase}${path}`, {
        method: options.method ?? "GET",
        headers: { "Content-Type": "application/json", ...(options.headers ?? {}) },
        body: options.body ? JSON.stringify(options.body) : undefined,
        credentials: "same-origin",
        signal: controller.signal,
      });
      const payload = await response.json().catch(() => null);
      if (!response.ok) {
        throw { httpStatus: response.status, code: payload?.error?.code, message: payload?.error?.message };
      }
      return { ok: true, data: payload };
    } catch (error) {
      if (error && typeof error === "object" && "httpStatus" in error) {
        return { ok: false, error: normalizeError(error), offline: false };
      }
      if (controller.signal.aborted) {
        return { ok: false, error: normalizeError({ code: "REQUEST_TIMEOUT" }), offline: false };
      }
      return { ok: false, error: normalizeError({ code: "NETWORK_OFFLINE" }), offline: true };
    } finally {
      window.clearTimeout(timeout);
    }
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
    if (mode === "live") {
      const response = await request("/context");
      if (!response.ok) return { ok: false, error: response.error };
      return { ok: true, data: { ...response.data, synthetic: false } };
    }
    await sleep(120);
    return { ok: true, data: deepClone(DATASET) };
  }

  async function searchPlaces(query) {
    if (!query || !query.trim()) return { ok: true, items: [] };
    if (mode === "live") {
      const response = await request(`/places/search?q=${encodeURIComponent(query)}`);
      if (!response.ok) return { ok: false, error: response.error };
      return { ok: true, items: response.data?.items ?? [] };
    }
    await sleep(140);
    return { ok: true, items: searchLocalPlaces(query) };
  }

  async function queryPlans(request_) {
    const { plan } = request_;
    if (mode === "live") {
      const response = await request("/planning/query", {
        method: "POST",
        body: { plan, revision: request_.revision, date: plan.startDate },
      });
      if (!response.ok) return { ok: false, error: response.error };
      return { ok: true, data: response.data };
    }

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

  async function sendAiMessage(text) {
    if (mode === "live") {
      const response = await request("/ai/chat", { method: "POST", body: { message: text }, timeoutMs: 20000 });
      if (!response.ok) return { ok: false, error: response.error };
      return { ok: true, data: response.data };
    }
    await sleep(600);
    return { ok: false, error: normalizeError({ code: "AI_UNAVAILABLE" }) };
  }

  return {
    mode,
    setScenario,
    loadDataset,
    searchPlaces,
    queryPlans,
    sendAiMessage,
  };
}

export function errorText(error) {
  return error?.message ?? ERROR_MESSAGES.UNKNOWN_ERROR;
}
