import { el } from "./ui.js";
import { errorText } from "./api.js";

const $ = (selector) => document.querySelector(selector);
const action = (text, click, attrs = {}) => el("button", {
  class: "button button-secondary", text, on: { click }, attrs: { type: "button", ...attrs },
});
const time = (utc) => new Date(utc.endsWith("Z") ? utc : utc + "Z")
  .toLocaleString("zh-CN", { timeZone: "Asia/Shanghai", hour12: false });

function choose(title, options) {
  const dialog = el("dialog", { class: "auth-dialog saved-dialog", attrs: { "aria-label": title } },
    el("p", { text: title }), el("div", { class: "auth-actions" },
      options.map(([label, callback, disabled]) => action(label, () => {
        dialog.close();
        callback?.();
      }, { disabled }))));
  document.body.append(dialog);
  dialog.addEventListener("close", () => dialog.remove(), { once: true });
  dialog.showModal();
}

export function mountItineraries({ api, account, current, selection, restore, trips, expand, recalculate }) {
  const panel = $("#saved-panel");
  const list = $("#saved-list");
  const notice = $("#list-status");
  const saveButton = $("#save-trip");
  const status = $("#save-status");
  const details = $("#saved-details");
  const more = $("#account-more");
  let rows = [];
  let moreRows = false;
  let busy;
  let unknown;
  let listRevision = 0;

  function menuOpen(open) {
    more.setAttribute("aria-expanded", String(open));
  }
  more.onclick = () => menuOpen(more.getAttribute("aria-expanded") !== "true");
  document.addEventListener("click", (event) => {
    if (!more.contains(event.target)) menuOpen(false);
  });
  document.addEventListener("keydown", (event) => {
    if (event.key === "Escape" && more.getAttribute("aria-expanded") === "true") {
      menuOpen(false);
      more.focus();
    }
  });

  function displayList(visible) {
    panel.hidden = !visible;
    $("#panel-head").hidden = visible;
    $("#panel-body").hidden = visible;
    if (visible) {
      expand();
      $("#panel-body").hidden = true;
      panel.scrollTop = 0;
      $("#saved-back").focus();
    } else {
      listRevision++;
      rows = [];
      list.replaceChildren();
      notice.replaceChildren();
    }
    render();
  }

  function render() {
    const { trip, reason, dirty, quiet, canRecalculate } = current();
    const saved = trip.saved;
    const writing = busy?.command?.operation === "SAVE" && busy.trip === trip;
    const retry = Boolean(unknown);
    saveButton.disabled = Boolean(busy || !retry && (reason || !panel.hidden || saved && !dirty));
    saveButton.textContent = retry ? "核对结果" : writing ? "保存中…" : trip.failure ? "保存失败，重试"
      : saved && !dirty && !reason ? "已保存" : "保存行程";
    saveButton.title = retry ? "核对上一次操作的结果" : reason || saveButton.textContent;
    $("#my-trips").disabled = Boolean(busy || retry);
    $("#my-trips").textContent = busy && !busy.command && panel.hidden ? "读取中…" : "我的行程";
    $("#saved-new").disabled = Boolean(busy || retry);
    list.inert = Boolean(busy || retry);
    status.replaceChildren();
    if (retry) status.append("上次操作的结果待核对。", action("核对结果", resolveUnknown));
    else if (trip.failure) status.append(trip.failure);
    else if (reason) {
      if (!quiet) status.append(reason);
      if (canRecalculate) status.append(action("重新计算", recalculate));
    } else if (dirty) status.append(writing && busy.revision === trip.revision ? "正在保存…" : "未保存");
    details.hidden = !saved;
    details.replaceChildren();
    if (saved) {
      const { dataset, preference, suggestedRegion, explanation, intent, conditions } = saved;
      const window = conditions.firstDepartureWindow;
      details.append(el("summary", { text: `${saved.name} · ${time(saved.updatedAt)} 保存 · ${dataset.version}` }),
        el("p", { text: [dataset.importedAt ? `时刻表 · 导入时间 ${time(dataset.importedAt)}（北京时间）`
          : "时刻表 · 未提供导入时间", dataset.sourceUrl, dataset.attribution].filter(Boolean).join("\n") }),
        el("p", { text: [intent, preference && "偏好 · " + preference, suggestedRegion && "AI 建议目的地区域 · " + suggestedRegion,
          window && `首班车 ${window.earliest ?? "不限"} 至 ${window.latest ?? "不限"}`, explanation].filter(Boolean).join("\n") }));
      if (saved.liveSegments) {
        details.append(el("p",{text:"保存时的车次 · 未刷新余票"}));
        for (const t of saved.liveSegments) details.append(el("p",{text:
          t.trainCode + " " + t.from + " " + t.departureAt.slice(0,16).replace("T"," ") + " → " +
          t.to + " " + t.arrivalAt.slice(0,16).replace("T"," ")}));
      }
    }
  }

  function run(job, send, complete) {
    if (busy) return;
    const saving = job.command?.operation === "SAVE";
    const trigger = saving ? saveButton : panel.hidden ? $("#my-trips") : document.activeElement;
    busy = job;
    render();
    const cancel = () => {
      if (busy !== job) return;
      busy = undefined;
      render();
      if (!panel.hidden) notice.textContent = "操作已取消";
    };
    void account.protectedAction({
      trigger,
      label: saving ? "登录并保存" : "登录并查看",
      snapshot: job,
      currentSnapshot: () => busy === job && (unknown === job || job.valid()) ? job : undefined,
      send: (_, owner) => send(owner),
      cancel,
      complete(result) {
        if (busy !== job) return;
        busy = undefined;
        complete(result);
        render();
      },
    });
  }

  function read(path, complete) {
    const revision = listRevision;
    const valid = () => revision === listRevision;
    run({ valid }, (owner) => api.itineraries(owner, path), (result) => {
      if (!valid()) return;
      if (result.ok) complete(result.data);
      else {
        if (panel.hidden) displayList(true);
        notice.replaceChildren(errorText(result.error), action("重试", () => read(path, complete)));
      }
    });
  }

  function loadPage(next = false) {
    if (busy || unknown) return;
    const cursor = next && rows.at(-1);
    const path = cursor ? "?" + new URLSearchParams({ before: cursor.updatedAt, cursor: cursor.id }) : "";
    notice.textContent = "正在读取行程…";
    read(path, (page) => {
      if (panel.hidden) displayList(true);
      rows = cursor ? rows.concat(page.items) : page.items;
      moreRows = page.hasMore;
      renderRows();
    });
  }

  function renderRows() {
    notice.textContent = rows.length ? "" : "暂无行程";
    list.replaceChildren(...rows.map((row) => {
      const open = action("", () => openTrip(row.id));
      open.className = "saved-open";
      open.append(el("strong", { text: row.name }), el("span", { text: row.route }),
        el("span", { text: `${row.departureDate} 出发` }), el("small", { text: `${time(row.updatedAt)} 修改` }));
      const item = el("article", { class: "saved-row" }, open);
      const options = el("div", { class: "saved-options", attrs: { hidden: true } },
        action("重命名", () => rename(item, row)),
        action("删除", () => choose(`删除「${row.name}」？`, [
          ["取消"], ["确认删除", () => manage("DELETE", row)],
        ])));
      const toggle = action("更多", () => {
        options.hidden = !options.hidden;
        toggle.setAttribute("aria-expanded", String(!options.hidden));
      }, { "aria-label": `${row.name} 更多`, "aria-expanded": "false" });
      item.append(toggle, options);
      return item;
    }));
    if (moreRows) list.append(action("加载更多", () => loadPage(true)));
  }

  function rename(item, row) {
    const input = el("input", { class: "date-input", attrs: { value: row.name, "aria-label": "行程名" } });
    const submit = () => {
      const name = input.value.trim();
      if (!name || [...name].length > 40) {
        notice.textContent = "行程名须为 1 至 40 个字符";
        input.focus();
      } else manage("RENAME", row, name);
    };
    input.onkeydown = (event) => {
      if (event.key === "Enter" && !event.isComposing) submit();
      if (event.key === "Escape") renderRows();
    };
    item.replaceChildren(input, el("div", { class: "saved-options" }, action("取消", renderRows), action("确认", submit)));
    input.select();
  }

  function manage(operation, row, name) {
    const command = { operation, name, id: row.id, baseVersion: row.version, clientRequestId: crypto.randomUUID() };
    const revision = listRevision;
    write({ command, valid: () => listRevision === revision });
  }

  function save(after, copy = false, confirmed = false) {
    const { trip, reason } = current();
    if (busy || unknown || reason) return;
    trip.failure = undefined;
    const revision = trip.revision;
    const saved = copy ? undefined : trip.saved;
    if (saved && !confirmed) {
      choose("确认用当前方案更新「" + saved.name + "」？", [
        ["取消"], ["另存为新行程",()=>{ if (current().trip===trip && revision===trip.revision) save(after,true); }],
        ["确认更新",()=>{ if (current().trip===trip && revision===trip.revision) save(after,false,true); }]
      ]);
      return;
    }
    const chosen = structuredClone(selection());
    const command = structuredClone({ operation: "SAVE", id: saved?.id, baseVersion: saved?.version,
      selection: chosen.liveSelection ? {liveSelection:chosen.liveSelection} : chosen, clientRequestId: crypto.randomUUID() });
    const valid = () => current().trip === trip && revision === trip.revision && !current().reason;
    write({ command, chosen, trip, revision, valid, after, source: current().source });
  }

  function resolveUnknown() {
    if (unknown && !busy) write(unknown);
  }

  function write(job) {
    const { command, trip, revision, after } = job;
    const { operation, id, baseVersion, clientRequestId } = command;
    const query = (owner) => api.itineraries(owner, "/requests/" + clientRequestId);
    const uncertain = (result) => (!result.httpStatus && !result.ok) || result.httpStatus >= 500
      || (result.ok && !result.data?.id);
    if (!panel.hidden) notice.textContent = unknown ? "正在核对结果…" : "正在提交…";
    run(job, async (owner) => {
      if (unknown) {
        const check = await query(owner);
        if (check.httpStatus !== 404) return check;
      }
      const result = await api.itineraries(owner, "", command);
      if (busy !== job || !uncertain(result)) return result;
      unknown = job;
      const check = await query(owner);
      return check.ok || check.httpStatus === 401 ? check : result;
    }, (result) => {
      if (uncertain(result) || unknown && !result.ok && result.httpStatus === 401) {
        unknown = job;
        notice.replaceChildren("操作结果待核对。", action("核对结果", resolveUnknown));
        return;
      }
      unknown = undefined;
      if (!result.ok) {
        const message = errorText(result.error);
        if (trip && ["DATASET_NOT_ACTIVE", "DATASET_NOT_FOUND"].includes(result.error.code)) {
          trip.stale = true;
          trip.failure = undefined;
        } else if (trip) trip.failure = message;
        if (!panel.hidden) notice.textContent = message;
        if (trip === current().trip && ["ITINERARY_CONFLICT", "NOT_FOUND"].includes(result.error.code)) {
          const options = [["继续编辑", () => displayList(false)]];
          if (result.httpStatus === 409) options.push(["查看最新", () => {
            if (current().trip === trip) openTrip(id, true);
          }]);
          const revision = trip.revision;
          options.push(["另存为新行程", () => {
            if (current().trip === trip && revision === trip.revision) save(undefined, true);
          }, Boolean(current().reason)]);
          choose(message, options);
        } else if (!panel.hidden) notice.append(action("刷新列表", () => loadPage()));
        return;
      }
      if (operation === "SAVE") {
        const { conditions, preference, explanation, intent, suggestedRegion } = job.chosen;
        const { dataset, route } = job.source;
        trip.saved = { ...result.data, name: id ? trip.saved.name : route, dataset,
          conditions, preference, explanation, intent, suggestedRegion, liveSegments:job.chosen.liveSegments };
        trip.savedRevision = revision;
        trip.failure = undefined;
        if (job.valid()) after?.();
      } else {
        for (const entry of trips.values()) {
          if (entry.saved?.id !== id) continue;
          if (operation === "DELETE") {
            entry.failure = undefined;
            entry.saved = undefined;
            entry.savedRevision = undefined;
            entry.revision = (entry.revision ?? 0) + 1;
          } else if (entry.saved.version === baseVersion) {
            Object.assign(entry.saved, result.data, { name: command.name });
          }
        }
        if (!panel.hidden) loadPage();
      }
    });
  }

  function guard(proceed, conflict = false) {
    if (busy || unknown) return;
    const { trip, dirty, reason } = current();
    if (!dirty) return proceed();
    const revision = trip.revision;
    const view = listRevision;
    const valid = () => view === listRevision && current().trip === trip && trip.revision === revision;
    choose("当前行程有未保存的修改", [
      ["继续编辑", () => displayList(false)],
      ["放弃修改", () => { if (valid()) proceed(); }],
      [conflict ? "另存为新行程" : "保存行程", () => {
        if (valid()) save(() => { if (valid()) proceed(); }, conflict);
      }, Boolean(reason)],
    ]);
  }

  function openTrip(id, conflict = false) {
    if (!conflict && current().trip.saved?.id !== id) {
      for (const entry of trips.values()) {
        if (entry.saved?.id === id) {
          guard(() => {
            displayList(false);
            restore(undefined, entry);
            openTrip(id);
          });
          return;
        }
      }
    }
    const { trip } = current();
    guard(() => {
      const revision = trip.revision;
      notice.textContent = "正在打开行程…";
      read("/" + id, (data) => {
        if (current().trip !== trip || trip.revision !== revision) {
          notice.textContent = "当前行程已变化，请重新打开";
          return;
        }
        displayList(false);
        restore(data);
      });
    }, conflict);
  }

  $("#saved-back").onclick = () => displayList(false);
  $("#saved-new").onclick = () => guard(() => {
    displayList(false);
    restore();
  });
  saveButton.onclick = () => unknown ? resolveUnknown() : save();
  $("#my-trips").onclick = () => loadPage();
  return {
    render, guard,
    reset() {
      busy = unknown = undefined;
      displayList(false);
    },
  };
}
