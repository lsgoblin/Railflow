function append(parent, tag, message) {
  const el = document.createElement(tag);
  el.textContent = message;
  parent.append(el);
  return el;
}

export function stationNotice(code, parentSignal, source) {
  const board = document.createElement("details");
  board.className = "station-notice";
  append(board,"summary","出发站当前公告");
  append(board,"small","仅显示当前公告，与行程日期无关。");
  const filter = append(board,"input","");
  filter.type = "search";
  filter.className = "date-input";
  filter.placeholder = "按车次筛选";
  filter.setAttribute("aria-label","筛选公告车次");
  const output = append(board,"div","");
  output.className = "station-notice-output";
  output.setAttribute("role","status");
  let controller, data;

  function clear() {
    controller?.abort();
    data = undefined;
    source.replaceChildren();
    output.replaceChildren();
  }
  function render() {
    output.replaceChildren();
    if (!data) return;
    source.textContent = data.station + "公告 · " + data.source.source + " " + data.source.queriedAt.replace("T"," ");
    append(output,"small",data.station + " · 可能缓存 30 分钟，检票和正晚点以车站公告为准。");
    if (data.omitted) append(output,"small",data.omitted + " 条记录无法核实，已略过。");
    const rows = data.entries.filter(r=>r.trainCode.includes(filter.value.trim().toUpperCase()));
    if (!rows.length) append(output,"p","暂未查到符合条件的车次。");
    for (const row of rows) {
      const item = document.createElement("article");
      output.append(item);
      append(item,"strong",row.departureAt.slice(5,16).replace("T"," ") + "  " + row.trainCode + "  " + (row.status || "状态未知"));
      append(item,"div",(row.origin || "—") + " → " + (row.destination || "—"));
      append(item,"div",row.gate || "检票口未知");
    }
  }
  async function refresh() {
    clear();
    controller = new AbortController();
    const {signal} = controller;
    output.textContent = "正在查询车站公告…";
    try {
      const response = await fetch("/api/live/board?station=" + encodeURIComponent(code),
        {signal,cache:"no-store"});
      const result = await response.json();
      if (signal.aborted) return;
      if (!response.ok || result.error) {
        output.textContent = "车站公告暂时无法核实，请重试。";
        return;
      }
      data = result;
      render();
    } catch {
      if (!signal.aborted) output.textContent = "查询失败，请重试。";
    }
  }
  filter.oninput = () => { if (data) render(); };
  parentSignal.addEventListener("abort", clear, {once:true});
  board.ontoggle = () => {
    if (board.open && !parentSignal.aborted) refresh();
    else clear();
  };
  return board;
}
