import { el, createButton } from "./ui.js";
import { secondsLabel } from "./route-comparison.js";

function summary(candidate, names) {
  const { plan, metrics } = candidate;
  const transfers = plan.live ? plan.transfers : plan.legs.reduce((total, leg) => total + leg.transfers, 0);
  const simulated = !plan.live && plan.legs.some(l => l.trains.some(t => t.trip.calendarSource?.startsWith("SIMULATED_")));
  return names.map((name, i) => name + (plan.nodes[i].stayDays ? "（" + plan.nodes[i].stayDays + "天）" : ""))
    .join(" → ") + " · 交通 " + secondsLabel(metrics.travelSeconds) + " · 换乘 " + transfers +
    " 次 · 停留 " + secondsLabel(metrics.staySeconds) + (simulated ? " · 含模拟推算" : "");
}

export function orderTrial(current, names, body, query) {
  const movable = body.nodes.map((node, i) => i).filter(i => i && i < names.length - 1 &&
    !body.nodes[i].arrivalStopId && !body.nodes[i].departureStopId);
  if (movable.length < 2) return null;
  const output = el("div", { attrs: { role: "status" } });
  let pending;
  const checks = movable.map(i => el("input", { attrs: { type: "checkbox", value: i }, on: { change: reset } }));
  const selected = () => checks.filter(c => c.checked).map(c => Number(c.value));
  const run = createButton({ label: "试算互换", variant: "secondary", onClick: calculate });
  run.disabled = true;
  function reset() {
    pending?.abort();
    output.replaceChildren();
    run.disabled = selected().length !== 2;
    for (const c of checks) c.disabled = !c.checked && !run.disabled;
  }
  async function calculate() {
    const [a, b] = selected();
    const nodes = [...body.nodes];
    const swapped = [...names];
    for (const list of [nodes, swapped]) [list[a], list[b]] = [list[b], list[a]];
    const request = pending = new AbortController();
    run.disabled = true;
    output.textContent = "正在试算…";
    const response = await query({ ...body, nodes }, request.signal);
    if (request.signal.aborted || !output.isConnected) return;
    run.disabled = false;
    const option = response.data?.candidates?.[0];
    if (!response.ok || !option?.metrics || option.plan.datasetVersion !== current.plan.datasetVersion) {
      output.textContent = response.ok ? "没有同版可行方案。" : "试算失败，请重试。";
      return;
    }
    const saving = current.metrics.travelSeconds - option.metrics.travelSeconds;
    output.replaceChildren(el("p", { text: "原顺序 · " + summary(current, names) }),
      el("p", { text: "试算 · " + summary(option, swapped) }),
      el("strong", { text: saving > 0 ? "互换可缩短交通耗时 " + secondsLabel(saving) : "互换未缩短交通耗时" }));
  }
  return el("details", { class: "rail-preferences", on: { toggle: e => {
    if (!e.target.open) { checks.forEach(c => c.checked = false); reset(); }
  } } }, el("summary", { text: "检查绕行 · 对比途经顺序" }),
    el("p", { text: "勾选两个途经点，携停留天数互换。只看建议，不改变行程。" }),
    checks.map((c, j) => el("label", { class: "field" }, c, (movable[j] + 1) + " · " + names[movable[j]])),
    run, output);
}
