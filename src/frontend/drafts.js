/* 本机草稿：只写 localStorage，不做服务端保存。
 * 一趟行程对应一份草稿；记录是当前行程的快照（城市节点、日期与换乘条件）。
 * 读取与写入分开探测：写失败（配额等）不影响读取已有草稿。
 */

const STORAGE_KEY = "railflow.drafts.v1";

function isDraftRecord(draft) {
  return Boolean(draft && typeof draft === "object" && typeof draft.draftId === "string" &&
    draft.plan && typeof draft.plan === "object" && Array.isArray(draft.plan.nodes));
}

function readRaw() {
  try {
    return { ok: true, raw: window.localStorage.getItem(STORAGE_KEY) };
  } catch {
    return { ok: false, unavailable: true, error: { code: "UNKNOWN_ERROR", message: "浏览器本地存储不可用" } };
  }
}

function readStore() {
  const raw = readRaw();
  if (!raw.ok) return raw;
  if (raw.raw == null) return { ok: true, entries: [] };
  let parsed;
  try {
    parsed = JSON.parse(raw.raw);
  } catch {
    parsed = undefined;
  }
  if (!Array.isArray(parsed)) {
    return { ok: false, corrupt: true, error: { code: "DRAFT_STORAGE_CORRUPT", message: "本机草稿数据已损坏，无法读取" } };
  }
  return { ok: true, entries: parsed };
}

function writeAll(items) {
  window.localStorage.setItem(STORAGE_KEY, JSON.stringify(items));
}

function nodeName(node) {
  return node?.cityName ?? node?.city?.name ?? "";
}

function makeTitle(nodes) {
  if (!nodes || nodes.length === 0) return "未命名行程";
  const first = nodeName(nodes[0]);
  const last = nodeName(nodes[nodes.length - 1]);
  if (!first && !last) return "未命名行程";
  if (nodes.length === 1) return first || "未命名行程";
  return `${first || "未命名"} → ${last || "未命名"}`;
}

function clone(value) {
  return structuredClone(value);
}

export function draftStorageStatus() {
  const store = readStore();
  if (!store.ok) return store.unavailable ? "unavailable" : "corrupt";
  return store.entries.every(isDraftRecord) ? "ok" : "mixed";
}

export function invalidDraftCount() {
  const store = readStore();
  return store.ok ? store.entries.filter((entry) => !isDraftRecord(entry)).length : 0;
}

export function listDrafts() {
  const store = readStore();
  if (!store.ok) return [];
  return store.entries
    .filter(isDraftRecord)
    .slice()
    .sort((a, b) => String(b.updatedAt ?? "").localeCompare(String(a.updatedAt ?? "")))
    .map((draft) => clone(draft));
}

export function saveDraft(plan) {
  const store = readStore();
  if (!store.ok) return { ok: false, error: store.error };
  const valid = store.entries.filter(isDraftRecord);
  const invalid = store.entries.filter((entry) => !isDraftRecord(entry));
  const now = new Date().toISOString();
  const currentId = plan.draftId ?? null;
  const draftId = currentId ?? `draft-${Date.now().toString(36)}-${Math.random().toString(36).slice(2, 6)}`;
  const snapshot = {
    nodes: clone(plan.nodes ?? []),
    startDate: plan.startDate ?? plan.departureDate ?? "",
  };
  if (plan.departureDate) snapshot.departureDate = plan.departureDate;
  if (plan.referenceDate) snapshot.referenceDate = plan.referenceDate;
  if (Number.isFinite(plan.minimumTransferMinutes)) {
    snapshot.minimumTransferMinutes = plan.minimumTransferMinutes;
  }
  const draft = {
    draftId,
    title: makeTitle(plan.nodes),
    updatedAt: now,
    synthetic: true,
    plan: snapshot,
  };
  // 保留无法读取的原始记录，避免保存时静默丢失；也不设上限淘汰已有草稿。
  const next = [draft, ...valid.filter((item) => item.draftId !== draftId), ...invalid];
  try {
    writeAll(next);
    return { ok: true, draft: clone(draft) };
  } catch {
    return { ok: false, error: { code: "UNKNOWN_ERROR", message: "无法写入浏览器本地存储" } };
  }
}

export function getDraft(draftId) {
  const store = readStore();
  if (!store.ok) return null;
  const draft = store.entries.filter(isDraftRecord).find((item) => item.draftId === draftId);
  return draft ? clone(draft) : null;
}

export function removeDraft(draftId) {
  const store = readStore();
  if (!store.ok) return { ok: false, error: store.error };
  const next = store.entries.filter((item) => !(isDraftRecord(item) && item.draftId === draftId));
  try {
    writeAll(next);
    return { ok: true };
  } catch {
    return { ok: false, error: { code: "UNKNOWN_ERROR", message: "无法更新浏览器本地存储" } };
  }
}

export function clearInvalidDrafts() {
  const store = readStore();
  if (!store.ok) return { ok: false, error: store.error };
  const valid = store.entries.filter(isDraftRecord);
  const removed = store.entries.length - valid.length;
  try {
    writeAll(valid);
    return { ok: true, removed };
  } catch {
    return { ok: false, error: { code: "UNKNOWN_ERROR", message: "无法更新浏览器本地存储" } };
  }
}

export function clearDrafts() {
  try {
    window.localStorage.removeItem(STORAGE_KEY);
    return { ok: true };
  } catch {
    return { ok: false, error: { code: "UNKNOWN_ERROR", message: "无法更新浏览器本地存储" } };
  }
}
