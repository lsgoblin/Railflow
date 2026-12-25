import { stationNotice } from "./live-board.js?v=live5";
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
const stamp = s => [s.source,s.queriedAt.replace("T"," ")].filter(Boolean).join(" ");
const time = s => s.slice(5,16).replace("T"," ");
function journeyTime({departureAt,arrivalAt}) {
  const days = (Date.parse(arrivalAt.slice(0,10))-Date.parse(departureAt.slice(0,10)))/86400000;
  const minutes = Math.round((Date.parse(arrivalAt)-Date.parse(departureAt))/60000);
  const duration = minutes >= 60 ? Math.floor(minutes/60) + "小时" : "";
  return time(departureAt) + " — " + arrivalAt.slice(11,16) + (days ? " +" + days + "天" : "") +
    " · " + duration + (minutes%60 ? minutes%60 + "分" : "");
}
function statusText(result) {
  if (result.reason === "SELECT_STATION") return "请指定可核实的车站";
  if (result.reason === "EXPIRED") return "余票已过期，请重新查询";
  switch (result.status) {
    case "PENDING_DATE": return "该日尚不可查";
    case "NO_MATCH": return "暂未查到符合条件的车次，不能据此判断停运";
    case "CONNECTION_FAILED": return "未找到满足条件的衔接";
    default: return "查询失败，请重试";
  }
}

const trackIssues = {
  INSTANCE_MISMATCH: "车次或日期不一致",
  UNVERIFIED_ORDER: "经停顺序未核实",
  BOUNDARY_MISMATCH: "乘车站或到发时间不一致",
  ROUTE_CONFLICT: "本地车次与经停信息不一致",
  AMBIGUOUS_TRIP: "有多趟候选车次，无法确定",
  NO_REFERENCE_ROUTE: "未找到相符的历史线路",
  AMBIGUOUS_GEOMETRY: "历史线路走向不一致",
  UNVERIFIED_GEOMETRY: "历史线路无法核实",
  NO_SHAPE: "本地车次缺少轨迹数据",
  INVALID_SHAPE: "轨迹坐标异常",
  INVALID_STATION_COORDINATE: "车站坐标异常",
  BOUNDARY_UNRESOLVED: "无法定位乘车区间",
  BOUNDARY_AMBIGUOUS: "乘车区间存在多个可能位置"
};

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
    const seats = seatLabels(t.seats.filter(s => !seatType || s.seatType === seatType));
    return [t.trainCode, t.from, "→", t.to, journeyTime(t),
      seats.join("、")].filter(Boolean).join(" ");
  });
  if (result.status !== "MATCHED") lines.push([result.nextDate,statusText(result)].filter(Boolean).join(" "));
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

function seatLabels(seats, expired = false) {
  const hasPrice = seats.some(s => s.publishedPrice);
  const labels = seats.map(seat => {
    const state = { AVAILABLE:"有票", NONE:"无票", UNKNOWN:"余票未知", COUNT:seat.count + " 张" }[seat.availability];
    const price = seat.publishedPrice ? "公布价 ¥" + seat.publishedPrice : hasPrice ? "价格未知" : "";
    return [seat.seatType, expired ? "" : state, price].filter(Boolean).join(" · ");
  });
  if (!hasPrice) labels.push("价格未知");
  return labels;
}

export function mountLive(input, version, redraw, now, onAdopt, onEdit, cityNames, fitRoute) {
  const output = $("#live-output");
  const refreshButton = $("#live-refresh");
  const sources = document.createElement("div");
  $("#history-source summary")?.after(sources);
  let current, controller, expiry, selected, received, active, applied, tracks;
  const key = () => JSON.stringify([version(),input()]);
  const lines = new Map(), pending = new Map(), checked = new Set(), rows = new Map();
  const verified = new Map();

  function setLoading(loading) {
    refreshButton.disabled = loading;
    refreshButton.setAttribute("aria-busy",String(loading));
    refreshButton.textContent = loading ? "查询中…" : "查询车次";
  }
  function clear() {
    clearTimeout(expiry);
    controller?.abort();
    controller = undefined;
    setLoading(false);
    expanded = false;
    checked.clear();
    tracks?.abort();
    current = selected = received = active = applied = undefined;
    verified.clear();
    lines.clear();
    pending.clear();
    rows.clear();
    output.replaceChildren();
    sources.replaceChildren();
  }
  function check() { if (current && current !== key()) clear(); }
  for (const el of document.querySelectorAll("#live-seat,#live-stock")) {
    el.addEventListener("change", () => { clear(); onEdit(); });
  }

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
  async function loadTrack(train,{stops,status,source},signal) {
    status.textContent = "正在核对经停站…";
    source.replaceChildren();
    stops.replaceChildren();
    try {
      const data = verified.get(train) ?? await post("track",train,signal);
      if (signal.aborted) return;
      for (const s of data.stops) text(stops,"div",s.name + " · " + s.arrival + " / " + s.departure);
      if (data.source) text(source,"div","经停 · " + stamp(data.source));
      const shape = data.geometry;
      const level = data.matchLevel;
      const reference = level === "L3" || level === "L4";
      if (shape || level) text(source,"div",["轨迹",level === "STOPS" ? "经停核验" : level,
        shape?.datasetVersion,shape?.source,shape?.tripId && "来源行程 " + shape.tripId,
        shape?.shapeId && "轨迹编号 " + shape.shapeId].filter(Boolean).join(" · "));
      if (shape?.status === "READY" && shape.points?.length > 1) {
        verified.set(train,data);
        lines.set(train,shape);
        const inferred = ["GTFS_PROXY","GTFS_OSM_PROXY","GTFS_OSM_SECTION","HISTORICAL_PROXY","INFERRED_UNVERIFIED"];
        const note = inferred.includes(shape.sourceType) ? "轨迹含推算，未核验" :
          reference ? "" :
          shape.sourceType === "HISTORICAL_MATCH" ? "历史匹配轨迹" :
          shape.accuracy === "APPROXIMATE" ? "轨迹近似截取" : "";
        status.textContent = [reference && "历史参考轨迹，非实际运行核验",note].filter(Boolean).join(" · ");
      } else {
        const issue = trackIssues[data.reason ?? shape?.reason];
        status.textContent = issue ? "无可靠轨迹：" + issue :
          data.stops.length ? "无可靠轨迹" : "经停与线路暂不可用，请重试";
      }
      redraw();
    } catch {
      if (!signal.aborted) status.textContent = "经停与线路查询失败，请重试";
    }
  }

  function show(train) {
    const row = document.createElement("article");
    row.tabIndex=-1;
    rows.set(train,row);
    output.append(row);
    text(row,"strong",train.trainCode + " · " + train.from + " → " + train.to);
    text(row,"div",journeyTime(train));
    const expiredLabels = seatLabels(train.seats,true);
    seatLabels(train.seats).forEach((label,i) => text(row,"div",label).dataset.expiredLabel = expiredLabels[i]);
    const section = text(sources,"section","");
    text(section,"strong",[train.trainCode,train.from + " → " + train.to,time(train.departureAt)].join(" · "));
    text(section,"div","余票 · " + stamp(train.tickets));
    if (train.price) text(section,"div","公布价 · " + stamp(train.price));
    const status = text(row,"small","");
    status.setAttribute("role","status");
    const toggle = action(row,"经停与线路",() => {
      detail.stops.hidden = !detail.stops.hidden;
      toggle.setAttribute("aria-expanded",String(!detail.stops.hidden));
      if (detail.stops.hidden) return;
      selected = train;
      redraw();
      if (!detail.stops.childElementCount) track(train,detail,tracks.signal);
    });
    toggle.setAttribute("aria-expanded","false");
    const detail = {status,stops:text(row,"div",""),source:text(section,"div","")};
    detail.stops.hidden = true;
    row.append(stationNotice(train.fromCode, tracks.signal, text(section,"div","")));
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
    sources.replaceChildren();
    text(sources,"div","北京时间 · 公布价仅供参考，非出票价");
    if (result.bookingDates?.length) text(result.status === "PENDING_DATE" ? output : sources,"small","可查日期 " + bookingWindow(result.bookingDates));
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
        const arrival = p.trains.at(-1).arrivalAt;
        const sameDay = t.departureAt.slice(0,10) === arrival.slice(0,10);
        const label = [i+1 + " · " + p.trains.map(t=>t.trainCode).join(" / "),
          time(t.departureAt).slice(-5) + " → " + (sameDay ? arrival.slice(11,16) : time(arrival)),
          p.transfers ? p.transfers + " 换乘" : p.legs.length > 1 ? p.legs.length + " 段" : "直达",
          body.seatType ? metrics(p,p)["公布价"] : ""].filter(Boolean).join("  ");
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
        action(list,label + " · " + metrics(p,p)["总耗时"],()=>{
          display(i);
          output.querySelector('[aria-pressed="true"]').focus();
        }).setAttribute("aria-pressed",String(index===i));
      }
      if (!expanded && choices.length>3) action(output,"更多方案",()=>{ expanded=true; display(index); });
      text(output,"small","查看第 " + (index+1) + " 项，共 " + choices.length + " 项" +
        (applied==null ? "" : " · 已采用第 " + (applied+1) + " 项"));
    }
    if (!id) text(output,"p",statusText(result));
    if (result.nextDate) text(output,"p","待续查日期 · " + result.nextDate);
    if (result.trains.length > 1 && body.seatType && (result.total || result.knownSubtotal)) {
      const cost = result.total ? "公布价合计 ¥" + result.total : "已知小计 ¥" + result.knownSubtotal + " · 总价未知";
      text(output,"div",body.seatType + " · " + cost);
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
    // Plan sources cover the whole search, not necessarily the displayed segment.
    const shared = (result.sources ?? []).filter(s => !/\/(tickets|price)$/.test(s.source));
    if (shared.length) {
      text(sources,"strong","本次查询");
      for (const s of shared) text(sources,"div",stamp(s));
    }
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
    notice.textContent = "余票已过期，请重新查询。";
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
    if (controller && current===key()) return;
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
    setLoading(true);
    const { signal } = controller;
    output.textContent = "正在核对车站与车次…";
    redraw();
    try {
      const result = await queryLive(body,signal);
      if (signal.aborted || key()!==current) return;
      accept(result);
    } catch {
      if (!signal.aborted) output.textContent = "查询失败，请重试。";
    } finally {
      if (controller?.signal===signal) {
        controller = undefined;
        setLoading(false);
      }
    }
  }
  refreshButton.onclick = refresh;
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
    if ($("#live-rail").hidden) return null;
    const trains = displayedTrains();
    const shapes = trains.filter(t=>lines.has(t)).map((t,i)=>({key:"live"+i,candidateId:"live"+i,
      role:t===selected ? "selected" : "current",points:lines.get(t).points,source:lines.get(t).source}));
    return { lines:shapes, missing:trains.length-shapes.length, plan:null, train:selected ?? trains[0], trains };
  } };
}
