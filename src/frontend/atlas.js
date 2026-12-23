import { el } from "./ui.js";

const day = value => Date.parse(value.slice(0, 10));
const time = value => value.slice(11, 16);
const offset = (value, start) => {
  const days = (day(value) - day(start)) / 86400000;
  return days > 0 ? " +" + days + " 天" : "";
};

export function journeyCard({ nodes, plan, date, preview }) {
  const trains = plan?.legs.flatMap(leg => leg.trains) ?? [];
  const first = trains[0], last = trains.at(-1);
  const ready = first && !plan.emptyReason && plan.legs.length === nodes.length - 1;
  const card = el("section", { class: "ticket" });
  const heading = !ready ? (nodes.length ? "行程规划" : "开始规划行程")
    : trains.length === 1 ? first.trip.trainName + " · 直达"
    : (plan.legs.length > 1 ? trains.length + " 段 · " : "") + "换乘 " + (trains.length - plan.legs.length) + " 次";
  card.append(el("div", { class: "ticket-row" }, el("strong", { text: heading }),
    el("small", { text: (preview ? "预览中" : ready ? "已应用" : "") + (trains.some(t => t.trip.calendarSource?.startsWith("SIMULATED_"))
      ? " · 含模拟推算" : plan?.dateOffsetDays ? " · 历史回放" : "") })));
  if (!ready) card.append(el("div", { class: "ticket-route",
    text: nodes.map(n => n.city.name).join(" → ") || "搜索城市或车站，或在地图上选点" }));
  let arrival = "";
  if (ready) {
    const start = first.departureDateTime, end = last.arrivalDateTime;
    const minutes = Math.round((Date.parse(end) - Date.parse(start)) / 60000);
    const duration = [Math.floor(minutes / 60) && Math.floor(minutes / 60) + " 小时",
      minutes % 60 && minutes % 60 + " 分"].filter(Boolean).join(" ");
    card.append(el("div", { class: "ticket-times" },
      el("span", { text: first.trip.from.stopName }), el("span", { text: last.trip.to.stopName }),
      el("b", { text: time(start) }), el("small", { text: duration || "0 分" }), el("b", { text: time(end) })));
    arrival = "北京时间" + offset(end, start);
    date = start.slice(0, 10);
  }
  if (date) card.append(el("div", { class: "ticket-row ticket-date" }, "出发 " + date, el("span", { text: arrival })));
  return card;
}

export function timeline(train, datasetVersion, start, api, select, refresh) {
  const { trip } = train;
  function row(stop, label) {
    return el("button", { class: "station-row", dataset: { stop: stop.stopId }, attrs: { type: "button", title: stop.stopId, "aria-pressed": "false" },
      on: { click: () => select(stop.stopId) } }, el("time", { text: label }), el("span", { text: stop.stopName }));
  }
  const details = el("details", { class: "mid-stops" }, el("summary", { text: "沿途停站" }));
  const body = el("div", { attrs: { role: "status" } });
  details.append(body);
  let loaded = false;
  details.addEventListener("toggle", async () => {
    if (!details.isConnected) return;
    if (!details.open || loaded) {
      refresh();
      return;
    }
    loaded = true;
    body.textContent = "读取停站中…";
    const response = await api.loadTripStops({ datasetVersion, tripId: trip.tripId,
      referenceServiceDate: train.referenceServiceDate });
    if (!details.isConnected) return;
    if (!response.ok) {
      loaded = false;
      body.textContent = "无法读取停站，收起后展开重试";
      return;
    }
    const stops = response.data.stops.filter(s => s.stopSequence > trip.boardSequence && s.stopSequence < trip.alightSequence);
    body.replaceChildren();
    if (!stops.length) body.textContent = "区间内无其他停站";
    const base = response.data.stops.find(s => s.stopSequence === trip.boardSequence)?.departureSeconds;
    for (const stop of stops) {
      const stamp = stop.arrivalSeconds ?? stop.departureSeconds;
      let label = "时刻未知";
      if (stamp != null && base != null) {
        const local = new Date(Date.parse(train.departureDateTime.slice(0, 19) + "Z") + (stamp - base) * 1000).toISOString();
        label = time(local) + offset(local, start);
      }
      body.append(row(stop, label));
    }
    refresh();
  });
  return [row(trip.from, time(train.departureDateTime) + offset(train.departureDateTime, start)),
    details, row(trip.to, time(train.arrivalDateTime) + offset(train.arrivalDateTime, start))];
}
