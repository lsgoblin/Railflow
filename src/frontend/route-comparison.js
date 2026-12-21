import { createButton, el, formatDayOffset, formatDuration } from "./ui.js";

const MAX_SELECTED = 3;
const COLLAPSED_COUNT = 3;

function beijingTimestamp(value) {
  return Date.parse(value.replace(/^\+(\d{5})-/, "+0$1-"));
}

function calendarDay(value) {
  return beijingTimestamp(`${value.split("T")[0]}T00:00:00+08:00`);
}

function dateTime(value, dayOffset = 0) {
  const [date, time] = value.split("T");
  return `${date} ${time.slice(0, 5)} ${formatDayOffset(dayOffset)}`.trim();
}

export function secondsLabel(seconds) {
  return [seconds >= 60 && formatDuration(Math.floor(seconds / 60)),
    (seconds % 60 || !seconds) && (seconds % 60) + "秒"].filter(Boolean).join("") || "0秒";
}

export function comparisonMetrics(plan, stats, baseline) {
  const trains = plan.legs.flatMap((leg) => leg.trains);
  const departure = trains[0].departureDateTime;
  const arrival = trains.at(-1).arrivalDateTime;
  return [
    `${plan.legs.reduce((count, leg) => count + leg.transfers, 0)} 次`,
    dateTime(departure),
    dateTime(arrival, (calendarDay(arrival) - calendarDay(departure)) / 86_400_000),
    formatDuration(Math.floor((beijingTimestamp(arrival) - beijingTimestamp(departure)) / 60_000)),
    "未知",
    `${trains.length} 段票价未知`,
    ...(!stats ? Array(7).fill("未知") : [
      secondsLabel(stats.travelSeconds), secondsLabel(stats.rideSeconds), secondsLabel(stats.waitSeconds),
      secondsLabel(stats.staySeconds), stats.crossCount + " 次", stats.matched + "/" + stats.trains,
      arrivalDifference(arrival, baseline),
    ]),
  ];
}

function arrivalDifference(arrival, baseline) {
  if (!baseline) return "—";
  const seconds = (beijingTimestamp(arrival) - beijingTimestamp(baseline)) / 1000;
  return seconds ? (seconds > 0 ? "晚到 " : "早到 ") + secondsLabel(Math.abs(seconds)) : "同时到达";
}

const metricNames = ["换乘次数", "首次出发", "最终到达", "全程耗时（含停留）", "历史费用", "缺失项",
  "交通耗时", "乘车", "等待（含接驳）", "主动停留", "跨站", "G/D/C 前缀", "对比当前到达"];

export function renderRouteComparison(group, { previewId, view, adopt, back, refresh }) {
  const { candidates, checked, comparing, expanded, selectedId } = group;
  const baseline = candidates.find(c => c.candidateId === selectedId).plan.legs.at(-1).trains.at(-1).arrivalDateTime;
  const options = candidates.map((candidate, index) => ({ ...candidate, label: `方案 ${index + 1}` + (candidate.plan.legs.some(leg =>
    leg.trains.some(train => train.trip.calendarSource?.startsWith("SIMULATED_"))) ? " · 含模拟推算" : ""),
    metrics: comparisonMetrics(candidate.plan, candidate.metrics, baseline) }));
  const section = el("section", { class: "route-comparison", attrs: { "aria-label": "铁路候选方案" } });
  const control = (label, key, onClick, disabled = false, variant = "secondary", ariaLabel) =>
    createButton({ label, variant, disabled, onClick, ariaLabel, attrs: { "data-comparison-focus": key } });

  if (previewId) {
    const { label } = options.find(({ candidateId }) => candidateId === previewId);
    section.append(el("h2", { class: "results-title", text: `路线预览 · ${label}`, attrs: { tabindex: "-1" },
      dataset: { comparisonFocus: "preview" } }),
    el("div", { class: "compare-bar" },
      control("返回", "preview-back", back),
      control("采用方案", "adopt", adopt, false, "primary")));
    return section;
  }

  if (comparing) {
    const selected = options.filter(({ candidateId }) => checked.has(candidateId));
    const table = el("table", { class: "compare-table" },
      el("thead", {}, el("tr", {}, el("th", { attrs: { scope: "col" }, text: "指标" }),
        selected.map(({ label }) => el("th", { attrs: { scope: "col" }, text: label })))),
      el("tbody", {}, metricNames.map((name, index) => el("tr", {},
        el("th", { attrs: { scope: "row" }, text: name }), selected.map(({ label, metrics }) =>
          el("td", {}, el("span", { class: "comparison-mobile-label", attrs: { "aria-hidden": "true" }, text: label }),
            metrics[index]))))));
    section.append(el("h2", { class: "results-title", text: "方案比较", attrs: { tabindex: "-1" },
      dataset: { comparisonFocus: "table" } }), table, el("div", { class: "compare-bar" },
      control("返回列表", "back", () => { group.comparing = false; refresh("open"); }),
      selected.filter(({ candidateId }) => candidateId !== selectedId).map(({ candidateId, label }) =>
        control(`查看${label}路线`, `view-compared-${candidateId}`, () => view(candidateId)))));
    return section;
  }

  const list = el("ol", { class: "comparison-options" });
  const collapsed = options.slice(0, COLLAPSED_COUNT);
  const current = options.find(({ candidateId }) => candidateId === selectedId);
  if (current && !collapsed.includes(current)) collapsed[COLLAPSED_COUNT - 1] = current;
  for (const { candidateId, label, metrics } of expanded ? options : collapsed) {
    const active = candidateId === selectedId;
    const checkbox = el("input", {
      attrs: { type: "checkbox", checked: checked.has(candidateId),
        disabled: !checked.has(candidateId) && checked.size >= MAX_SELECTED },
      dataset: { comparisonFocus: `check-${candidateId}` },
      on: { change: (event) => {
        if (event.target.checked && checked.size < MAX_SELECTED) checked.add(candidateId);
        else checked.delete(candidateId);
        refresh(`check-${candidateId}`);
      } },
    });
    list.append(el("li", { class: "plan-card comparison-option", dataset: { candidateId, selected: active } },
      el("div", { class: "comparison-option-head" },
        el("strong", { text: `${label}${active ? " · 当前方案" : ""}`, attrs: { tabindex: active ? "-1" : null },
          dataset: { comparisonFocus: active ? `use-${candidateId}` : null } }),
        el("label", {}, checkbox, el("span", { text: "加入比较", attrs: { "aria-hidden": "true" } }),
          el("span", { class: "visually-hidden", text: `${label}加入比较` }))),
      el("p", { text: `换乘 ${metrics[0]} · ${metrics[3]} · 历史费用未知` }),
      el("p", { text: `交通 ${metrics[6]} · 等待 ${metrics[8]} · G/D/C ${metrics[11]}` }),
      !active && el("p", { text: "对比当前 · " + metrics[12] }),
      el("p", { text: `${metrics[1]} → ${metrics[2]}` }),
      !active && control("查看路线", `use-${candidateId}`, () => view(candidateId), false, "secondary", `查看${label}路线`)));
  }
  section.append(el("h2", { class: "results-title", text: "铁路候选 · " + (group.rankLabel || "换乘最少") }), list);
  if (options.length > COLLAPSED_COUNT) section.append(control(expanded ? "收起更多方案" : "更多方案", "more", () => {
    group.expanded = !expanded;
    refresh("more");
  }));
  section.append(el("div", { class: "compare-bar" },
    el("span", { class: "compare-bar-label", text: `已勾选 ${checked.size} 项，可比较 2–3 项` }),
    control("比较", "open", () => { group.comparing = true; refresh("table"); }, checked.size < 2, "primary"),
    control("清除选择", "clear", () => { checked.clear(); refresh("check-" + options[0].candidateId); }, !checked.size, "ghost")));
  return section;
}
