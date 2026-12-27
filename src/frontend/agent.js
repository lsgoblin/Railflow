import { el } from "./ui.js";

const endpoint = "/api/agent/turns";
const local = { mode: "same-origin", credentials: "same-origin", redirect: "error", cache: "no-store" };
const uuid = /^[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}$/;
const tools = new Map([["search_city", "查询城市"], ["search_station", "核对车站"], ["search_trains", "查询车次与票价"]]);
const outcomes = new Map([["NO_MATCH", "没有匹配项"], ["PENDING_DATE", "日期未开放"],
  ["DATE_REQUIRED", "待确认出发日，未查车"], ["DESTINATION_REQUIRED", "待确认终点，未查车"],
  ["ALREADY_REQUESTED", "本轮已请求，未重复查询"],
  ["CONNECTION_FAILED", "无法衔接"], ["UPSTREAM_ERROR", "数据暂不可用"]]);

export function cancelAgent(requestId, owner) {
  // Aborting fetch alone does not revoke an operation already accepted by Spring.
  return fetch(`${endpoint}/${requestId}`, { ...local, method: "DELETE", keepalive: true,
    headers: { "X-RailFlow-Account": owner } }).catch(() => {});
}

function check(valid) {
  if (!valid) throw new Error("Invalid agent response");
}

export async function requestAgent(body, signal, progress, owner) {
  const response = await fetch(endpoint, { ...local, method: "POST", signal,
    headers: { "Content-Type": "application/json", Accept: "application/x-ndjson, application/json", "X-RailFlow-Account": owner },
    body: JSON.stringify(body) });
  if (!response.ok) {
    const data = await response.json().catch(() => null);
    return { type: "failed", httpStatus: response.status, error: data?.error };
  }
  check(response.headers.get("Content-Type")?.split(";")[0] === "application/x-ndjson");
  const reader = response.body.pipeThrough(new TextDecoderStream("utf-8", { fatal: true })).getReader();
  let pending = "", conversation, terminal;
  const calls = new Map();
  function frame(line) {
    const event = JSON.parse(line);
    check(!terminal && event.requestId === body.requestId && event.routeVersion === body.routeVersion);
    if (!conversation) {
      check(event.type === "started" && uuid.test(event.conversationId) &&
        (!body.conversationId || body.conversationId === event.conversationId));
      conversation = event.conversationId;
      if (event.item) progress({ item: event.item });
      return;
    }
    check(event.conversationId === conversation);
    switch (event.type) {
      case "progress":
        check(typeof event.message === "string");
        return progress({ message: event.message });
      case "tool": {
        const { callId, name, phase, outcome } = event;
        check(tools.has(name) && typeof callId === "string" && callId.length);
        if (phase === "start") {
          check(!calls.has(callId));
          calls.set(callId, name);
        } else {
          check(phase === "end" && calls.get(callId) === name);
          calls.set(callId, null);
        }
        const message = phase === "start" ? `正在${tools.get(name)}…` : `${tools.get(name)}：${outcomes.get(outcome) ?? "已完成"}`;
        return progress({ message, calls: calls.size });
      }
      case "text":
        check(typeof event.text === "string");
        return progress({ text: event.text });
      case "result":
        check(typeof event.reply === "string" && event.reply.trim() && Array.isArray(event.candidates));
        break;
      case "failed":
        check(typeof event.error?.message === "string" && typeof event.error.code === "string");
        break;
      case "cancelled": break;
      default: check(false);
    }
    terminal = event;
  }
  try {
    while (true) {
      const { value, done } = await reader.read();
      signal.throwIfAborted();
      if (done) break;
      const lines = (pending + value).split("\n");
      pending = lines.pop();
      for (const line of lines) frame(line);
      check(pending.length <= 1024 * 1024);
    }
    if (pending) frame(pending);
    check(terminal);
    return terminal;
  } finally {
    void reader.cancel().catch(() => {});
  }
}

const beijing = s => new Date(Date.parse(s) + 28800000).toISOString().replace("T", " ");
const stamp = s => `${s.source} ${beijing(s.queriedAt).slice(0, 19)}`;
const time = s => beijing(s).slice(5, 16);
const money = amount => typeof amount === "string" && /^\d+\.\d{2}$/.test(amount);

function fareLabel(fare, complete) {
  const { seatType, knownSubtotal, total, missingPrices } = fare;
  if (complete && missingPrices === 0 && money(total)) return `${seatType}　合计 ¥${total}`;
  const known = money(knownSubtotal) ? `已知小计 ¥${knownSubtotal}` : "价格未知";
  return `${seatType}　${known}${missingPrices ? `，缺价 ${missingPrices} 段` : ""}，总价未知`;
}

function trainRow(train, now, onlyAvailable, refresh) {
  const minutes = Math.round((Date.parse(train.arrivalAt) - Date.parse(train.departureAt)) / 60000);
  const duration = `${minutes >= 60 ? `${Math.floor(minutes / 60)} 小时 ` : ""}${minutes % 60} 分钟`;
  const row = el("section", { class: "agent-train" },
    el("strong", { text: `${train.trainCode}　${train.from} → ${train.to}` }),
    el("div", { text: `${time(train.departureAt)} 发 → ${time(train.arrivalAt)} 到` }),
    el("small", { text: `历时 ${duration} · ${beijing(train.departureAt).slice(0, 10)} 乘车` }));
  const queried = train.tickets.queriedAt;
  const midnight = Date.parse(beijing(queried).slice(0, 10) + "T00:00:00+08:00") + 86400000;
  const expiry = Math.min(Date.parse(queried) + 30000, midnight);
  const stock = [];
  for (const seat of train.seats) {
    const status = { COUNT: `${seat.count} 张`, AVAILABLE: "有票", NONE: "无票", UNKNOWN: "余票未知" }[seat.availability];
    const value = el("span", { text: status ?? "余票未知" });
    stock.push(value);
    row.append(el("div", { class: "agent-seat" }, el("span", { text: seat.seatType }),
      el("span", { text: money(seat.publishedPrice) ? `¥${seat.publishedPrice}` : "价格未知" }), value));
  }
  if (!stock.length) row.append(el("small", { text: "席别与余票未知" }));
  const notice = el("div", { attrs: { role: "status" } });
  row.append(notice, el("small", { text: `余票查询 ${time(queried)}:${beijing(queried).slice(17,19)}` }));
  if (refresh) row.append(refresh);
  function expire() {
    for (const value of stock) value.textContent = "—";
    const reason = { QUOTA: "查询额度已用尽", RATE_LIMIT: "查询过于频繁", TIMEOUT: "查询超时", RECHECK: "车次或站对未能核实，请重新查车" }[train.inventoryError];
    notice.textContent = (train.inventoryError ? `余票查询失败：${reason ?? "请稍后重试"}` : "余票已过期，待刷新")
      + (onlyAvailable ? "，暂不能确认有票" : "");
  }
  const left = expiry - now();
  if (train.inventoryError || train.inventoryState === "EXPIRED" || !(left > 0 && left <= 30000)) expire();
  else setTimeout(expire, left);
  return row;
}

export function agentCandidates(result, now, update) {
  if (!result.candidates.length) return;
  const box = el("div", { class: "agent-candidates" });
  const status = el("div", { attrs: { role: "status" } });
  const at = performance.now(), server = Date.parse(result.serverTime);
  const clock = () => Math.max(now(), (server || 0) + performance.now() - at);
  function refresh(text, option, segment) {
    if (!result.batch || !update) return null;
    const button = el("button", { text, attrs: { type: "button" } });
    button.onclick = async () => {
      const controls = box.querySelectorAll("button");
      controls.forEach(b => b.disabled = true);
      status.textContent = "正在核对过期区间…";
      try {
        const latest = await update(result.batch, option, segment);
        if (!latest || !box.isConnected) return;
        const next = agentCandidates(latest, now, update);
        const index = [...controls].indexOf(button);
        box.replaceWith(next);
        next.querySelectorAll("button")[index]?.focus({ preventScroll: true });
        next.firstChild.textContent = "已核对过期区间，方案顺序不变。";
      } catch (e) { status.textContent = e.message || "刷新失败，请稍后重试。"; }
      finally { controls.forEach(b => b.disabled = false); }
    };
    return button;
  }
  box.append(status, el("small", { text: "北京时间 · 历史公布价仅供参考，未修改行程。" }));
  if (result.batch && update) box.append(refresh("刷新全部余票"));
  result.candidates.forEach(({ id, plan, fares }, index) => {
    const complete = plan.status === "MATCHED";
    check(complete ? uuid.test(id) : !id && outcomes.has(plan.status));
    check(!result.status || plan.status === result.status);
    const label = complete ? `方案 ${index + 1}` : "仅核实以下区间，非完整方案";
    const card = el("section", { class: "agent-option" }, el("div", { class: "agent-option-head" },
      el("strong", { text: label }), refresh("刷新方案余票", index)));
    const details = el("details", {}, el("summary", { text: "来源与衔接" }));
    let segment = 0;
    check(plan.trains.length && plan.legs.length);
    for (const fare of fares) card.append(el("div", { text: fareLabel(fare, complete) }));
    if (!fares.length) card.append(el("div", { text: "公布价未知" }));
    for (const leg of plan.legs) {
      if (leg.index) card.append(el("strong", { text: `${leg.travelDate} 续程` }));
      leg.trains.forEach((train, i) => {
        const change = leg.connections[i - 1];
        if (change) card.append(el("div", { text: `换乘 ${change.waitSeconds / 60} 分钟` +
          (change.crossSeconds ? `，跨站接驳至少 ${Math.ceil(change.crossSeconds / 60)} 分钟` : "，同站") }));
        if (leg.index && !i) {
          const previous = plan.legs[leg.index-1].trains.at(-1);
          if (previous.to !== train.from) card.append(el("div", { text: `停留期间需换站：${previous.to} → ${train.from}` }));
        }
        card.append(trainRow(train, clock, result.query?.availableOnly, refresh("刷新区间余票", index, segment++)));
        details.append(el("strong", { text: `${train.trainCode} ${train.from} → ${train.to}` }),
          el("small", { text: `时刻查询：${beijing(train.scheduleAt || train.tickets.queriedAt).slice(0,19)}` }),
          el("small", { text: `余票来源：${stamp(train.tickets)}` }),
          el("small", { text: train.price ? `公布价来源：${stamp(train.price)}` : "未取得公布价，缺价不计为零" }));
        if (change) details.append(el("small", { text: `衔接 ${Math.floor(change.waitSeconds/60)} 分钟` }));
      });
    }
    if (plan.nextDate) card.append(el("div", { text: `待续查日期：${plan.nextDate}` }));
    card.append(details);
    box.append(card);
  });
  if (result.datasetVersion) box.append(el("small", { text: `铁路目录：${result.datasetVersion}` }));
  return box;
}
