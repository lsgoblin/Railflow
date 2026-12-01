import { errorText } from "./api.js";

// Leave room for intent and decision requests (24 s each) and two railway queries (10 s each).
export const AI_TURN_LIMITS = Object.freeze({ maxCalls: 6, timeoutMs: 75000 });

export class AiTurnError extends Error {
  constructor(reason, message) {
    super(message);
    this.reason = reason;
  }
}

export function createAiTurn({ id, routeVersion, onChange, limits: { maxCalls, timeoutMs } = AI_TURN_LIMITS }) {
  const controller = new AbortController();
  const { signal } = controller;
  const deadline = performance.now() + timeoutMs;
  const deadlineEpochMs = Date.now() + timeoutMs;
  let state = Object.freeze({ id, routeVersion, status: "processing", phase: "intent", reason: null, calls: 0 });
  let batchStatus;
  const timer = setTimeout(expire, timeoutMs);

  function update(fields) {
    state = Object.freeze({ ...state, ...fields });
    onChange?.(state);
  }

  function finish(status, reason, error) {
    if (state.status !== "processing") return false;
    clearTimeout(timer);
    if (status === "failed" || status === "cancelled") controller.abort(error);
    update({ status, phase: null, reason, message: error?.message });
    return true;
  }

  function fail(error) {
    if (!(error instanceof AiTurnError)) {
      error = new AiTurnError("service_error", "暂时无法完成本轮规划，请重试。");
    }
    return finish("failed", error.reason, error);
  }

  function expire() {
    fail(new AiTurnError("time_budget", "本轮规划达到时间上限，可重试或调整条件。"));
  }

  function isActive() {
    if (state.status === "processing" && performance.now() >= deadline) expire();
    return state.status === "processing";
  }

  function assertActive() {
    if (isActive()) return;
    signal.throwIfAborted();
    throw new Error("AI turn has ended");
  }

  function budget() {
    return Object.freeze({ remainingCalls: maxCalls - state.calls, deadlineEpochMs });
  }

  function assertBudget() {
    if (state.calls >= maxCalls) {
      fail(new AiTurnError("call_budget", "本轮规划达到调用次数上限，可重试或调整条件。"));
      signal.throwIfAborted();
    }
  }

  async function waitForResult(work) {
    let onAbort;
    const stopped = new Promise((_, reject) => {
      onAbort = () => reject(signal.reason);
      signal.addEventListener("abort", onAbort, { once: true });
    });
    try {
      const response = await Promise.race([Promise.resolve().then(() => {
        assertActive();
        return work(signal);
      }), stopped]);
      assertActive();
      return response;
    } finally {
      signal.removeEventListener("abort", onAbort);
    }
  }

  function assertCanCall() {
    assertActive();
    if (batchStatus === "pending") throw new Error("AI turn batch is pending");
    assertBudget();
  }

  async function call(phase, work) {
    assertCanCall();
    update({ phase });
    return waitForResult((signal) => {
      assertCanCall();
      // Publish the count after invoking work so a status listener cannot cancel between them.
      const dispatched = state = Object.freeze({ ...state, calls: state.calls + 1 });
      try {
        return work(signal);
      } finally {
        if (state === dispatched) onChange?.(state);
      }
    });
  }

  async function runBatch(phase, work) {
    assertActive();
    if (batchStatus) throw new Error("AI turn batch has already been sent");
    assertBudget();
    const dispatchedBudget = budget();
    batchStatus = "pending";
    try {
      update({ phase });
      const response = await waitForResult((signal) => work(signal, dispatchedBudget));
      assertActive();
      const count = response?.dispatchedCalls;
      if (response?.requestId !== id || !Number.isInteger(count) || count < 0 || count > dispatchedBudget.remainingCalls) {
        throw new AiTurnError("invalid_receipt", "本轮规划回执无效，请重试。");
      }
      update({ calls: state.calls + count });
      assertActive();
      return response;
    } finally {
      batchStatus = "settled";
    }
  }

  return {
    signal,
    get state() { return state; },
    get budget() { return budget(); },
    isActive,
    assertActive,
    call,
    runBatch,
    complete: () => finish("completed", "goal_reached"),
    needsInput: (reason = "needs_input") => finish("needs_input", reason),
    fail,
    cancel: (reason = "user_cancelled") => finish("cancelled", reason),
  };
}

export function requireAiResponse(response) {
  if (response?.ok && response.data) return response.data;
  const error = response?.error;
  if (error?.code === "DATE_OUTSIDE_COVERAGE") {
    throw new AiTurnError("date_outside_coverage", errorText(error));
  }
  const reason = ["REQUEST_TIMEOUT", "AI_TIMEOUT", "PLACE_SEARCH_TIMEOUT"].includes(error?.code)
    ? "service_timeout" : "service_error";
  throw new AiTurnError(reason, errorText(error));
}
