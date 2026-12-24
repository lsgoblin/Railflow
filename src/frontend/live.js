const $ = selector => document.querySelector(selector);
const text = (parent, tag, value) => {
  const child = document.createElement(tag);
  child.textContent = value;
  parent.append(child);
  return child;
};
const stamp = s => s ? s.source + " " + s.queriedAt.slice(5,19).replace("T"," ") : "";
const time = s => s.slice(5,16).replace("T"," ");
const states = { PENDING_DATE: "该日尚不可查", NO_MATCH: "暂未查到符合条件的车次，不能据此判断停运",
  CONNECTION_FAILED: "未找到满足条件的衔接", UPSTREAM_ERROR: "上游查询失败，请重试" };

async function post(path, body, signal) {
  const response = await fetch("/api/live/" + path, { method: "POST", signal,
    headers: { "Content-Type": "application/json" }, body: JSON.stringify(body) });
  const data = await response.json();
  if (!response.ok) throw new Error(data.error?.message || "查询失败");
  return data;
}

export function mountLive(input, version, redraw, now) {
  const output = $("#live-output");
  let current, controller, expiry, selected, shape;
  const key = () => JSON.stringify([version(),input()]);
  function clear() {
    clearTimeout(expiry);
    controller?.abort();
    current = selected = shape = undefined;
    output.replaceChildren();
  }
  function check() { if (current && current !== key()) clear(); }
  for (const el of document.querySelectorAll("#live-seat,#live-stock,#departure-date,#transfer-minutes,#rail-start,#rail-end"))
    el.addEventListener("input", () => { clear(); redraw(); });
  $("#live-rail").addEventListener("toggle", e => { if (!e.target.open) clear(); redraw(); });

  function show(train, signal) {
    const row = document.createElement("article");
    output.append(row);
    text(row,"strong",train.trainCode + " · " + train.from + " → " + train.to);
    text(row,"div",time(train.departureAt) + " — " + time(train.arrivalAt));
    for (const seat of train.seats) {
      const state = { AVAILABLE:"有", NONE:"无", UNKNOWN:"未知", COUNT:seat.count + " 张" }[seat.availability];
      text(row,"div",seat.seatType + " " + state + " · " + (seat.publishedPrice ? "¥" + seat.publishedPrice : "价格未知"));
    }
    text(row,"small","网上购买标记 · " + (train.canWebBuy == null ? "未知" : train.canWebBuy ? "是" : "否"));
    text(row,"small",[stamp(train.tickets), stamp(train.price) || "报价未知"].join(" · "));
    const button = text(row,"button","经停与线路");
    button.type = "button";
    button.className = "panel-tab";
    const detail = text(row,"div","");
    button.onclick = async () => {
      selected?.detail.replaceChildren();
      const selection = { train, detail };
      selected = selection;
      shape = undefined;
      redraw();
      detail.textContent = "核对经停站…";
      try {
        const data = await post("track",train,signal);
        if (signal.aborted || selection !== selected) return;
        detail.replaceChildren();
        for (const s of data.stops) text(detail,"div",s.name + " · " + s.arrival + " / " + s.departure);
        text(detail,"small",stamp(data.source));
        if (data.geometry?.status === "READY") {
          shape = data.geometry;
          text(detail,"small",shape.source);
        } else text(detail,"small","无可靠轨迹 · " + (data.reason ?? "请重试"));
        redraw();
      } catch {
        if (!signal.aborted && selected === selection) detail.textContent = "经停查询失败，请重试";
      }
    };
  }
  $("#live-refresh").onclick = async () => {
    clear();
    const body = input();
    if (body.nodes.length < 2) { output.textContent = "请至少添加两个城市"; redraw(); return; }
    current = key();
    controller = new AbortController();
    const { signal } = controller;
    output.textContent = "正在核对车站与车次…";
    redraw();
    try {
      let result = await post(body.nodes.length === 2 ? "direct" : "plans",body,signal);
      if (result.status === "NO_MATCH" && body.nodes.length === 2 && !signal.aborted)
        result = await post("plans",body,signal);
      if (signal.aborted || key() !== current) return;
      output.replaceChildren();
      text(output,"small","北京时间 · 公布价仅供参考，非出票价");
      if (result.bookingDates?.length) text(output,"small","可查至 " + result.bookingDates.at(-1));
      if (result.status !== "MATCHED") text(output,"p",result.reason === "SELECT_STATION" ?
        "车站无法唯一核实，请指定其他车站" : (states[result.status] + " " + (result.reason ?? "")));
      if (result.legs) {
        if (result.nextDate) text(output,"p","待续查日期 · " + result.nextDate);
        if (result.trains.length) {
          text(output,"strong","已核实区间 · 换乘 " + result.transfers + " 次");
          const cost = result.total ? "公布价合计 ¥" + result.total :
            result.knownSubtotal ? "已知小计 ¥" + result.knownSubtotal + " · 总价未知" : "价格未知";
          text(output,"div",body.seatType ? body.seatType + " · " + cost : "选择席别后可汇总公布价");
        }
        for (const leg of result.legs) {
          if (leg.index) text(output,"p","停留 " + (body.nodes[leg.index].stayDays ?? 1) + " 天 · " + leg.travelDate + " 续程");
          leg.trains.forEach((train,i) => {
            const connection = leg.connections[i-1];
            if (i) text(output,"p","换乘间隔 " + connection.waitSeconds / 60 + " 分钟" +
              (connection.crossSeconds ? " · 跨站接驳至少 " + Math.ceil(connection.crossSeconds/60) + " 分钟" : " · 同站"));
            show(train,signal);
          });
        }
        text(output,"small",result.limitations.join(" · "));
      } else for (const train of result.trains) show(train,signal);
      if (result.trains.length) {
        const until = Math.min(...result.trains.map(t => Date.parse(t.tickets.queriedAt))) + 30000;
        expiry = setTimeout(() => {
          clear();
          output.textContent = "余票查询已过期，请刷新。";
          redraw();
        }, Math.max(0,until - now()));
      }
    } catch (error) {
      if (!signal.aborted) output.textContent = "查询失败，请重试。" + error.message;
    }
  };
  return { clear, check, view() {
    if (!$("#live-rail").open) return null;
    const lines = shape ? [{ key: "live", candidateId: "live", role: "selected",
      points: shape.points, source: shape.source }] : [];
    return { lines, missing: shape ? 0 : 1, plan: null, train: selected?.train };
  } };
}
