const $ = selector => document.querySelector(selector);
function append(parent, tag, message) {
  const el = document.createElement(tag);
  el.textContent = message;
  parent.append(el);
  return el;
}

export function mountBoard(stations) {
  const board = $("#live-board");
  const station = $("#board-station");
  const filter = $("#board-filter");
  const output = $("#board-output");
  let controller, data;

  function clear() {
    controller?.abort();
    data = undefined;
    output.replaceChildren();
  }
  function render() {
    output.replaceChildren();
    if (!data) return;
    const label = data.source.queriedAt.slice(0,19).replace("T"," ");
    append(output,"small",data.station + " · " + data.source.source + " · 北京时间 " + label +
      " 查询。上游可能缓存 30 分钟，检票和正晚点以车站公告为准。");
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
    const term = station.value.trim().toUpperCase();
    if (!stations.size) {
      output.textContent = "站点目录尚未加载，请稍后重试。";
      return;
    }
    const matches = [...stations.values()].filter(s=>s.stopId===term || s.stopName===term);
    if (matches.length!==1) {
      output.textContent = "请输入完整站名或站码，例如北京南或 VNP。";
      return;
    }
    controller = new AbortController();
    const {signal} = controller;
    output.textContent = "正在查询车站公告…";
    try {
      const response = await fetch("/api/live/board?station=" + encodeURIComponent(matches[0].stopId),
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
  $("#board-query").onclick = refresh;
  station.oninput = () => { clear(); filter.value=""; };
  station.onkeydown = e => { if (e.key==="Enter") { e.preventDefault(); refresh(); } };
  filter.oninput = render;
  board.ontoggle = () => { if (!board.open) clear(); };
  return code => {
    board.open=true;
    station.value=code;
    filter.value="";
    board.scrollIntoView({block:"nearest"});
    refresh();
  };
}
