import { el } from "./ui.js";

const endpoint = "/api/agent/turns";
const local = { mode: "same-origin", credentials: "same-origin", redirect: "error", cache: "no-store" };
const uuid = /^[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}$/;
const tools = new Map([["search_city", "查询城市"], ["search_station", "核对车站"], ["search_trains", "查询车次与票价"]]);
const outcomes = new Map([["NO_MATCH", "没有匹配项"], ["PENDING_DATE", "日期未开放"],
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

const stamp = s => `${s.source} ${s.queriedAt.slice(0, 19).replace("T", " ")}`;
const time = s => s.slice(5, 16).replace("T", " ");
const money = amount => typeof amount === "string" && /^\d+\.\d{2}$/.test(amount);

function fareLabel(fare, complete) {
  const { seatType, knownSubtotal, total, missingPrices } = fare;
  if (complete && missingPrices === 0 && money(total)) return `${seatType}　合计 ¥${total}`;
  const known = money(knownSubtotal) ? `已知小计 ¥${knownSubtotal}` : "价格未知";
  return `${seatType}　${known}${missingPrices ? `，缺价 ${missingPrices} 段` : ""}，总价未知`;
}

function trainRow(train, inventory) {
  const row = el("section", { class: "agent-train" },
    el("strong", { text: `${train.trainCode}　${train.from} → ${train.to}` }),
    el("div", { text: `${time(train.departureAt)} 发 → ${time(train.arrivalAt)} 到` }));
  for (const seat of train.seats) {
    const status = { COUNT: `${seat.count} 张`, AVAILABLE: "有票", NONE: "无票", UNKNOWN: "余票未知" }[seat.availability];
    const stock = el("span", { text: ` · ${status ?? "余票未知"}` });
    inventory.push(stock);
    const price = money(seat.publishedPrice) ? `¥${seat.publishedPrice}` : "价格未知";
    row.append(el("div", {}, seat.seatType, stock, ` · ${price}`));
  }
  row.append(el("small", { text: `余票来源：${stamp(train.tickets)}` }));
  if (train.price) row.append(el("small", { text: `公布价来源：${stamp(train.price)}` }));
  return row;
}

export function agentCandidates(result, now) {
  if (!result.candidates.length) return;
  const box = el("div", { class: "agent-candidates" },
    el("small", { text: "北京时间，公布价仅供参考。仅展示本次核实的车次，未修改行程。" }));
  const inventory = [];
  let until = Infinity;
  result.candidates.forEach(({ id, plan, fares }, index) => {
    const complete = plan.status === "MATCHED";
    check(complete ? uuid.test(id) : !id && outcomes.has(plan.status));
    check(!result.status || plan.status === result.status);
    const label = complete ? `方案 ${index + 1}` : "仅核实以下区间，非完整方案";
    const card = el("details", { attrs: { open: index === 0 } },
      el("summary", { text: `${label}　${plan.trains.map(t => t.trainCode).join(" / ")}` }));
    check(plan.trains.length && plan.legs.length);
    for (const fare of fares) card.append(el("div", { text: fareLabel(fare, complete) }));
    if (!fares.length) card.append(el("div", { text: "公布价未知" }));
    for (const leg of plan.legs) {
      if (leg.index) card.append(el("strong", { text: `${leg.travelDate} 续程` }));
      leg.trains.forEach((train, i) => {
        const change = leg.connections[i - 1];
        if (change) card.append(el("div", { text: `换乘 ${change.waitSeconds / 60} 分钟` +
          (change.crossSeconds ? `，跨站接驳至少 ${Math.ceil(change.crossSeconds / 60)} 分钟` : "，同站") }));
        const queried = train.tickets.queriedAt;
        const midnight = Date.parse(queried.slice(0, 10) + "T00:00:00+08:00") + 86400000;
        until = Math.min(until, Date.parse(queried) + 30000, midnight);
        card.append(trainRow(train, inventory));
      });
    }
    if (plan.nextDate) card.append(el("div", { text: `待续查日期：${plan.nextDate}` }));
    box.append(card);
  });
  if (result.datasetVersion) box.append(el("small", { text: `铁路目录：${result.datasetVersion}` }));
  const expire = () => {
    for (const stock of inventory) stock.remove();
    box.prepend(el("strong", { text: "余票已过期，请重新查询。" }));
  };
  const left = until - Math.max(now(), Date.parse(result.serverTime) || 0);
  if (left > 0 && left <= 30000) setTimeout(expire, left);
  else expire();
  return box;
}
