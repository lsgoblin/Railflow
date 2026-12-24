import { stationNotice } from "./live-board.js?v=live4";
import { orderTrial } from "./rail-order.js";

function trialOption(plan, body, datasetVersion) {
  if (plan?.status!=="MATCHED") return null;
  const travelSeconds = plan.legs.reduce((seconds,leg)=>seconds+
    (Date.parse(leg.trains.at(-1).arrivalAt)-Date.parse(leg.trains[0].departureAt))/1000,0);
  const elapsed = (Date.parse(plan.trains.at(-1).arrivalAt)-Date.parse(plan.trains[0].departureAt))/1000;
  return { plan:{...plan,live:true,nodes:body.nodes,datasetVersion},
    metrics:{travelSeconds,staySeconds:elapsed-travelSeconds} };
}

function bookingWindow(dates) {
  const days = [...new Set(dates)].sort();
  const spans = [];
  for (const day of days) {
    const previous = spans.at(-1);
    if (previous && Date.parse(day)-Date.parse(previous.end)===86400000) previous.end=day;
    else spans.push({start:day,end:day});
  }
  return spans.map(({start,end})=>start===end ? start : start+" 至 "+end).join("、");
}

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

export function queryLive(body, signal) {
  return post("options?rank=" + encodeURIComponent(body.rank ?? ""),body,signal);
}

export function describeLive(result, seatType) {
  const lines = result.trains.map(t => {
    const seats = t.seats.filter(s => !seatType || s.seatType === seatType).map(seatLabel);
    return [t.trainCode, t.from, time(t.departureAt), "→", t.to, time(t.arrivalAt),
      seats.join("、"), stamp(t.tickets), stamp(t.price)].filter(Boolean).join(" ");
  });
  if (result.status !== "MATCHED") lines.push([result.nextDate,states[result.status],result.reason].filter(Boolean).join(" "));
  if (result.trains.length) lines.push("北京时间，公布价仅供参考。仅比较本次核实的候选。");
  return lines.join("\n");
}

function metrics(plan,baseline) {
  const ts = plan.trains;
  const minutes = ms => Math.round(ms/60000) + " 分";
  const elapsed = Date.parse(ts.at(-1).arrivalAt)-Date.parse(ts[0].departureAt);
  const ride = ts.reduce((sum,t)=>sum+Date.parse(t.arrivalAt)-Date.parse(t.departureAt),0);
  const gaps = plan.legs.flatMap(l=>l.connections);
  const wait = gaps.reduce((sum,c)=>sum+c.waitSeconds*1000,0);
  return {
    "换乘 / 跨站":plan.transfers + " / " + gaps.filter(c=>c.crossSeconds>0).length,
    "出发":time(ts[0].departureAt),"到达":time(ts.at(-1).arrivalAt),
    "到达差":minutes(Date.parse(ts.at(-1).arrivalAt)-Date.parse(baseline.trains.at(-1).arrivalAt)),
    "总耗时":minutes(elapsed),"乘车":minutes(ride),"等待":minutes(wait),
    "停留":minutes(elapsed-ride-wait),"交通耗时":minutes(ride+wait),
    "G/D/C":ts.filter(t=>/^[GDC]/.test(t.trainCode)).length + "/" + ts.length,
    "公布价":plan.total ? "¥"+plan.total : (plan.knownSubtotal ? "已知 ¥"+plan.knownSubtotal+" · " : "") + plan.missingPrices+" 段未知"
  };
}

function comparison(choices,checked,baseline) {
  const group = document.createElement("section");
  group.style.setProperty("--cols",checked.size);
  const columns = [...checked].map(i=>[i+1,metrics(choices[i].plan,baseline)]);
  for (const title of Object.keys(columns[0][1])) {
    const row = text(group,"div","");
    row.className = "live-metric";
    text(row,"b",title);
    for (const [i,values] of columns) text(row,"span",i + " · " + values[title]);
  }
  return group;
}

function seatLabel(seat) {
  const state = { AVAILABLE:"有", NONE:"无", UNKNOWN:"未知", COUNT:seat.count + " 张" }[seat.availability];
  return seat.seatType + " " + state + " · " + (seat.publishedPrice ? "¥" + seat.publishedPrice : "价格未知");
}

export function mountLive(input, version, redraw, now, onAdopt, onEdit, cityNames, fitRoute) {
  const output = $("#live-output");
  let current, controller, expiry, selected, received, active, applied, tracks, lastTime;
  const key = () => JSON.stringify([version(),input()]);
  const lines = new Map(), pending = new Map(), checked = new Set(), rows = new Map();
  const verified = new Map();

  function clear() {
    clearTimeout(expiry);
    controller?.abort();
    expanded = false;
    checked.clear();
    tracks?.abort();
    current = selected = received = active = applied = undefined;
    verified.clear();
    lines.clear();
    pending.clear();
    rows.clear();
    output.replaceChildren();
  }
  function check() { if (current && current !== key()) clear(); }
  for (const el of document.querySelectorAll("#live-seat,#live-stock")) {
    el.addEventListener("change", () => { clear(); onEdit(); });
  }
  $("#live-rail").addEventListener("toggle", e => { if (!e.target.open) clear(); redraw(); });

  function action(parent,label,fn) {
    const b = text(parent,"button",label);
    b.type = "button";
    b.className = "button button-secondary";
    b.onclick = fn;
    return b;
  }
  function track(train,detail,signal) {
    if (signal.aborted || lines.has(train)) return;
    if (!pending.has(train)) {
      pending.set(train,loadTrack(train,detail,signal).finally(() => {
        if (!signal.aborted) pending.delete(train);
      }));
    }
    return pending.get(train);
  }
  async function loadTrack(train,detail,signal) {
    detail.textContent = "正在核对经停站…";
    try {
      const data = verified.get(train) ?? await post("track",train,signal);
      if (signal.aborted) return;
      detail.replaceChildren();
      for (const s of data.stops) text(detail,"div",s.name + " · " + s.arrival + " / " + s.departure);
      text(detail,"small",stamp(data.source));
      if (data.geometry?.status === "READY") {
        verified.set(train,data);
        lines.set(train,data.geometry);
        text(detail,"small",data.geometry.source);
      } else text(detail,"small","无可靠轨迹 · " + (data.reason ?? "请重试"));
      redraw();
    } catch {
      if (!signal.aborted) detail.textContent = "经停查询失败，请重试";
    }
  }

  function show(train) {
    const row = document.createElement("article");
    row.tabIndex=-1;
    rows.set(train,row);
    output.append(row);
    text(row,"strong",train.trainCode + " · " + train.from + " → " + train.to);
    text(row,"div",time(train.departureAt) + " — " + time(train.arrivalAt));
    for (const seat of train.seats) text(row,"div",seatLabel(seat)).dataset.expiredLabel =
      seat.seatType + " 余票已过期 · " + (seat.publishedPrice ? "¥" + seat.publishedPrice : "价格未知");
    text(row,"small","网上购买标记 · " + (train.canWebBuy == null ? "未知" : train.canWebBuy ? "是" : "否"));
    text(row,"small",[stamp(train.tickets),stamp(train.price) || "报价未知"].join(" · "));
    const detail = document.createElement("div");
    action(row,"经停与线路",() => {
      selected = train;
      redraw();
      track(train,detail,tracks.signal);
    });
    row.append(stationNotice(train.fromCode, tracks.signal));
    row.append(detail);
    return detail;
  }

  function display(index) {
    tracks?.abort();
    tracks = new AbortController();
    lines.clear();
    pending.clear();
    rows.clear();
    selected = undefined;
    active = index;
    output.replaceChildren();
    const body = input();
    const choices = received.candidates;
    const { id, plan: result } = choices[index];
    text(output,"small","北京时间 · 公布价仅供参考，非出票价");
    if (result.bookingDates?.length) text(output,"small","可查日期 " + bookingWindow(result.bookingDates));
    if (choices.length > 1) {
      const compare = action(output,"比较所选方案",() => {
        if (checked.size<2) return;
        const table = comparison(choices,checked,choices[applied ?? active].plan);
        output.prepend(table);
        list.hidden = true;
        compare.hidden = true;
        action(table,"退出比较",()=>{ table.remove(); compare.hidden=false; list.hidden=false; });
      });
      compare.disabled = checked.size<2;
      const list = document.createElement("div");
      list.className = "live-choices";
      output.append(list);
      for (let i=0; i<(expanded ? choices.length : Math.min(choices.length,3)); i++) {
        const p = choices[i].plan;
        const t = p.trains[0];
        const label = [i+1 + " · " + p.trains.map(t=>t.trainCode).join(" / "),
          time(t.departureAt).slice(-5) + " → " + time(p.trains.at(-1).arrivalAt),
          p.transfers + " 换乘", body.seatType ? metrics(p,p)["公布价"] : ""].filter(Boolean).join("  ");
        const box = document.createElement("input");
        box.type = "checkbox";
        box.checked = checked.has(i);
        box.setAttribute("aria-label","比较方案 " + (i+1));
        box.onchange = () => {
          if (box.checked && checked.size===3) box.checked=false;
          if (box.checked) checked.add(i); else checked.delete(i);
          compare.disabled = checked.size<2;
        };
        list.append(box);
        action(list,label + " · " + metrics(p,p)["总耗时"],()=>display(i)).setAttribute("aria-pressed",String(index===i));
      }
      if (!expanded && choices.length>3) action(output,"更多方案",()=>{ expanded=true; display(index); });
      text(output,"small","查看第 " + (index+1) + " 项，共 " + choices.length + " 项" +
        (applied==null ? "" : " · 已采用第 " + (applied+1) + " 项"));
    }
    if (!id) text(output,"p",result.reason==="SELECT_STATION" ? "请指定可核实的车站" :
      states[result.status] + " " + (result.reason ?? ""));
    if (result.nextDate) text(output,"p","待续查日期 · " + result.nextDate);
    if (result.trains.length) {
      const cost = result.total ? "公布价合计 ¥" + result.total :
        result.knownSubtotal ? "已知小计 ¥" + result.knownSubtotal + " · 总价未知" : "价格未知";
      text(output,"div",body.seatType ? body.seatType + " · " + cost : "选择席别后可汇总公布价");
    }
    const details = new Map();
    const signal = tracks.signal;
    async function preview() {
      for (const [t,detail] of details) {
        if (signal.aborted) return;
        await track(t,detail,signal);
      }
      if (!signal.aborted && lines.size) fitRoute();
    }
    if (id) {
      action(output,"查看路线",preview);
      const use = action(output,applied===index ? "已采用" : "采用方案",async () => {
        if (signal.aborted) return;
        if (current!==key()) { clear(); redraw(); return; }
        if (expired()) return expire();
        applied = index;
        onAdopt(id,result,body);
        display(index);
      });
      use.dataset.liveAdopt = "";
      use.disabled = applied===index;
    }
    for (const leg of result.legs) {
      if (leg.index) text(output,"p","停留 " + (body.nodes[leg.index].stayDays ?? 1) + " 天 · " + leg.travelDate + " 续程");
      leg.trains.forEach((train,i) => {
        const c = leg.connections[i-1];
        if (c) text(output,"p","换乘间隔 " + c.waitSeconds/60 + " 分钟" +
          (c.crossSeconds ? " · 跨站接驳至少 " + Math.ceil(c.crossSeconds/60) + " 分钟" : " · 同站"));
        details.set(train,show(train));
      });
    }
    text(output,"small",result.limitations.join(" · "));
    if (id) {
      const trial = orderTrial(trialOption(result,body,received.datasetVersion),cityNames(),body,async (swapped,signal)=>{
        try {
          const batch = await queryLive(swapped,signal);
          return {ok:true,data:{candidates:[trialOption(batch.candidates[0].plan,swapped,batch.datasetVersion)]}};
        } catch { return {ok:false}; }
      });
      if (trial) output.append(trial);
    }
    redraw();
    if (expired()) expire();
    if (id) void preview();
  }
  let until, expanded;
  function expired() { return until <= now(); }
  function expire() {
    // Ticket freshness does not invalidate station matches or track requests.
    if (!received || output.querySelector("[data-live-expired]")) return;
    const notice = document.createElement("p");
    notice.dataset.liveExpired = "";
    notice.textContent = "余票已过期，路线仅供参考。请刷新后再采用。" + lastTime;
    output.prepend(notice);
    const use = output.querySelector("[data-live-adopt]");
    if (use) use.disabled = true;
    for (const seat of output.querySelectorAll("[data-expired-label]")) seat.textContent = seat.dataset.expiredLabel;
  }
  function accept(batch, adoptIndex = null) {
    clear();
    current = key();
    if (input().datasetVersion!==batch.datasetVersion) {
      output.textContent="铁路目录已变化，请刷新页面后重新查询。";
      redraw();
      return;
    }
    received = batch;
    const dates = batch.candidates.flatMap(item=>item.plan.trains.map(t=>Date.parse(t.tickets.queriedAt)));
    until = dates.length ? Math.min(...dates)+30000 : Infinity;
    lastTime = dates.length ? " 上次查票 " + stamp(batch.candidates[0].plan.trains[0].tickets) : "";
    if (dates.length && !expired()) expiry = setTimeout(expire,Math.max(0,until-now()));
    if (adoptIndex!=null && !expired()) {
      const item = batch.candidates[adoptIndex];
      if (!item?.id) { clear(); redraw(); return; }
      applied = adoptIndex;
      onAdopt(item.id,item.plan,input());
    }
    display(applied ?? 0);
  }
  async function refresh() {
    const previous = current===key() ? lastTime : "";
    clear();
    const body = input();
    if (!$("#departure-date").value || !$("#transfer-minutes").validity.valid || $("#itinerary").querySelector("input:invalid")) {
      output.textContent="请检查出发日期、换乘间隔和停留天数。";
      redraw();
      return;
    }
    if (body.nodes.length < 2) { output.textContent = "请至少添加两个城市"; redraw(); return; }
    current = key();
    controller = new AbortController();
    const { signal } = controller;
    output.textContent = "正在核对车站与车次…";
    redraw();
    try {
      const result = await queryLive(body,signal);
      if (signal.aborted || key()!==current) return;
      accept(result);
      if (previous && result.candidates[0].plan.status==="UPSTREAM_ERROR") text(output,"small",previous + " · 已失效");
    } catch (error) {
      if (!signal.aborted) output.textContent = "查询失败，请重试。" + error.message + previous;
    }
  }
  $("#live-refresh").onclick = refresh;
  // JSON duplicates trains in the summary and legs. Track, focus and draw
  // using the same ordered leg entries that created the detail rows.
  const displayedTrains = () => [...rows.keys()];
  return { clear, check, refresh, accept,
    focus(key) {
      const train = displayedTrains().filter(t=>lines.has(t))[Number(key.slice(4))];
      if (train) { selected=train; rows.get(train)?.focus(); redraw(); }
    },
    previewing: () => received!=null && active!==applied,
    view() {
    if (!$("#live-rail").open || $("#live-rail").hidden) return null;
    const trains = displayedTrains();
    const shapes = trains.filter(t=>lines.has(t)).map((t,i)=>({key:"live"+i,candidateId:"live"+i,
      role:t===selected ? "selected" : "current",points:lines.get(t).points,source:lines.get(t).source}));
    return { lines:shapes, missing:trains.length-shapes.length, plan:null, train:selected ?? trains[0], trains };
  } };
}
