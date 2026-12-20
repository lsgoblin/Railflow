import { el } from "./ui.js";

const action = (text, click, attrs = {}) => el("button", {
  class: "button button-secondary", text, attrs: { type: "button", ...attrs }, on: { click },
});

export function mountFavorites({ api, entry, login, expired, preview, clearPreview, targets, add }) {
  const states = new Map();
  const cards = new WeakMap();
  // Only successful display details survive closing the dialog, never an account change.
  const details = new Map();
  let pendingDetails = Promise.resolve();
  let session, previewId, scheduled = false;

  function closePreview(id) {
    if (id && id !== previewId) return;
    previewId = undefined;
    clearPreview();
  }

  function setAccount(owner) {
    if (session?.owner === owner) return;
    session?.controller.abort();
    session = owner == null ? null : { owner, controller: new AbortController(), requests: api.favorites(owner) };
    states.clear();
    details.clear();
    resetList();
    closePreview();
    updateButtons();
  }

  async function send(current, operation) {
    let result;
    try {
      result = await operation(current.requests, current.controller.signal);
    } catch {
      result = { ok: false };
    }
    if (session !== current) return;
    if (result?.httpStatus === 401) {
      setAccount(undefined);
      expired();
      login();
      return;
    }
    return result ?? { ok: false };
  }

  function paint(button) {
    const { id, cancel } = cards.get(button);
    const state = states.get(id);
    const unknown = state?.saved == null;
    button.disabled = !!state?.busy || (!!session && !state);
    if (cancel || unknown) button.removeAttribute("aria-pressed");
    else button.setAttribute("aria-pressed", String(state.saved));
    button.textContent = !session ? "收藏" : !state || state.busy === "read" ? "正在核对…"
      : unknown ? "重试核对收藏" : cancel ? (state.saved ? "取消收藏" : "已取消，刷新列表") : state.saved ? "已收藏" : "收藏";
    button.nextElementSibling.textContent = state?.message ?? "";
  }

  function updateButtons() {
    for (const button of document.querySelectorAll(".favorite-toggle")) {
      if (cards.has(button)) paint(button);
    }
    scheduleStatus();
  }

  function scheduleStatus() {
    if (!session || scheduled) return;
    scheduled = true;
    queueMicrotask(() => {
      scheduled = false;
      if (!session) return;
      const missing = new Set();
      for (const button of document.querySelectorAll(".favorite-toggle")) {
        const id = cards.get(button)?.id;
        if (id && !states.has(id)) missing.add(id);
      }
      const ids = [...missing];
      for (let i = 0; i < ids.length; i += 20) readStatus(ids.slice(i, i + 20));
    });
  }

  async function readStatus(ids, reconcile = false) {
    const pending = { busy: "read" };
    for (const id of ids) states.set(id, pending);
    updateButtons();
    const result = await send(session, (client, signal) => client.status(ids, signal));
    if (!result) return;
    const saved = result.ok && result.data?.favoritePoiIds;
    for (const id of ids) {
      if (states.get(id) !== pending) continue;
      if (!Array.isArray(saved) || !saved.includes(id)) details.delete(id);
      states.set(id, Array.isArray(saved) ? { saved: saved.includes(id) }
        : { message: "暂时无法核对收藏，请重试。" });
    }
    updateButtons();
    if (reconcile && Array.isArray(saved) && !states.get(ids[0])?.busy) {
      if (!saved.includes(ids[0])) closePreview(ids[0]);
      states.get(ids[0]).message = "操作结果已重新核对。";
      updateButtons();
      refreshList();
    }
  }

  async function toggle(button) {
    if (!button.isConnected) return;
    if (!session) return login();
    const { id, cityId, cancel, item } = cards.get(button);
    const state = states.get(id);
    if (state?.busy) return;
    if (state?.saved == null) return readStatus([id], true);
    if (cancel && !state.saved) return refreshList();
    const add = !state.saved;
    if (add && !cityId) {
      state.message = "暂时无法确认城市，请重新查询。";
      return updateButtons();
    }
    states.set(id, { saved: state.saved, busy: "write", message: "正在提交…" });
    updateButtons();
    const result = await send(session, (client, signal) => client.set(id, cityId, add, signal));
    if (!result) return;
    if (result.ok && (add ? result.data?.poiId === id && result.data.favorited === true : result.data === null)) {
      states.set(id, { saved: add });
      if (add) {
        const entry = { poiId: id, cityId, city: item.city, createdAt: result.data.createdAt,
          availability: "AVAILABLE", place: { ...item, distanceMeters: null } };
        if (usable(entry)) details.set(id, entry);
      } else {
        details.delete(id);
        closePreview(id);
      }
      refreshList();
    } else if (result.ok || !result.httpStatus || result.httpStatus === 500) {
      return readStatus([id], true);
    } else {
      states.set(id, { saved: !add, message: "收藏操作失败，请重试。" });
    }
    updateButtons();
  }

  function favoriteButton(item, cityId, cancel = false) {
    const button = action("收藏", () => toggle(button));
    button.classList.add("favorite-toggle");
    cards.set(button, { id: item.poiId, cityId, cancel, item });
    const group = el("span", { class: "favorite-control" }, button, el("small", { attrs: { role: "status" } }));
    paint(button);
    scheduleStatus();
    return group;
  }

  const filter = el("select", { attrs: { "aria-label": "按城市筛选收藏" }, on: { change: () => load() } });
  const count = el("p", { class: "favorite-count" });
  const notice = el("p", { attrs: { role: "status" } });
  const list = el("ul", { class: "favorite-list" });
  const more = action("加载更多", () => load(cursor));
  const dialog = el("dialog", { class: "favorites-dialog", attrs: { "aria-labelledby": "favorites-title" } },
    el("div", { class: "favorite-actions" },
      el("h2", { text: "景点收藏夹", attrs: { id: "favorites-title" } }),
      action("关闭", () => dialog.close())),
    count, filter, notice, list, more);
  document.body.append(dialog);
  let cursor, page;
  const rows = new Set();

  function resetList() {
    page?.abort();
    dialog.close();
    rows.clear();
    filter.replaceChildren();
    count.textContent = notice.textContent = "";
    list.replaceChildren();
    more.hidden = true;
    cursor = null;
  }

  dialog.addEventListener("close", () => {
    if (!dialog.open) resetList();
  });
  entry.addEventListener("click", () => {
    if (!session) return login();
    resetList();
    dialog.showModal();
    load();
  });

  function refreshList() {
    if (dialog.open) {
      filter.focus();
      load();
    }
  }

  async function load(after) {
    // Appending a page must not interrupt details already loading in earlier rows.
    if (!after) {
      page?.abort();
      page = new AbortController();
      pendingDetails = Promise.resolve();
    }
    const signal = page.signal;
    const cityId = filter.value;
    const label = filter.selectedOptions[0]?.dataset.city;
    if (!after) {
      rows.clear();
      list.replaceChildren();
      count.textContent = "";
    }
    more.hidden = true;
    notice.textContent = "正在读取收藏…";
    const result = await send(session, client => client.list(cityId, after, signal));
    if (!result || signal.aborted || !dialog.open) return;
    const data = result.data;
    if (!result.ok || !Array.isArray(data?.items) || !Array.isArray(data.cities)) {
      notice.replaceChildren("收藏夹暂时不可用。", action("重试", () => load(after)));
      return;
    }
    const options = data.cities.map(c => el("option", {
      text: (c.city || "城市不可用") + "（" + c.count + "）", attrs: { value: c.cityId },
      dataset: { city: c.city || "城市不可用" },
    }));
    if (cityId && !options.some(option => option.value === cityId)) {
      options.push(el("option", { text: label + "（0）", attrs: { value: cityId }, dataset: { city: label } }));
    }
    filter.replaceChildren(new Option("全部城市", ""), ...options);
    filter.value = cityId;
    count.textContent = "全部 " + data.total + " 处" + (cityId ? " · 当前城市 " + data.filteredTotal + " 处" : "");
    notice.textContent = !data.total ? "还没有收藏景点" : !data.filteredTotal ? "该城市暂无收藏" : "";
    if (cityId && !data.filteredTotal) notice.append(action("返回全部", () => { filter.value = ""; load(); }));
    for (const item of data.items) {
      if (rows.has(item.poiId)) continue;
      if (states.get(item.poiId)?.busy !== "write") states.set(item.poiId, { saved: true });
      const row = el("li");
      rows.add(item.poiId);
      list.append(row);
      const cached = details.get(item.poiId);
      if (cached && item.availability !== "UNAVAILABLE" && cached.cityId === item.cityId &&
          cached.createdAt === item.createdAt && item.city) {
        renderRow(row, { ...item, availability: "AVAILABLE", place: cached.place });
      } else {
        details.delete(item.poiId);
        renderRow(row, item);
        if (!usable(item) && item.availability === "RETRY") queueDetail(row, item);
      }
    }
    cursor = data.nextCursor;
    more.hidden = !cursor;
    updateButtons();
  }

  function usable(item) {
    const p = item.place;
    return item.availability === "AVAILABLE" && item.city && p?.poiId === item.poiId && p.name &&
      Number.isFinite(p.longitude) && Math.abs(p.longitude) <= 180 &&
      Number.isFinite(p.latitude) && Math.abs(p.latitude) <= 90;
  }

  function queueDetail(row, item) {
    const signal = page.signal;
    pendingDetails = pendingDetails.then(() => {
      if (signal.aborted || !row.isConnected || !dialog.open) return;
      return verify(row, item, fresh => renderRow(row, fresh));
    });
  }

  async function verify(row, item, done) {
    const signal = page.signal;
    const result = await send(session, client => client.detail(item.poiId, signal));
    if (!result || signal.aborted || !row.isConnected || !dialog.open) return;
    if (!states.get(item.poiId)?.saved) return refreshList();
    const fresh = result.data;
    if (result.ok && fresh?.poiId === item.poiId && fresh.cityId === item.cityId && usable(fresh)) {
      details.set(item.poiId, fresh);
      done(fresh);
    } else {
      details.delete(item.poiId);
      renderRow(row, { ...item, place: null, availability:
        result.httpStatus === 404 || fresh?.availability === "UNAVAILABLE" ? "UNAVAILABLE" : "RETRY" }, true);
    }
  }

  function renderRow(row, item, failed = false) {
    const valid = usable(item);
    const unavailable = item.availability === "UNAVAILABLE";
    const p = valid ? item.place : null;
    const note = el("p", { attrs: { role: "status" } });
    const tools = el("div", { class: "favorite-actions" });
    const loading = !valid && !unavailable && !failed;
    row.setAttribute("aria-busy", String(loading));
    if (failed && !unavailable) {
      const check = action("重试核验", () => {
        check.disabled = true;
        note.textContent = "正在核验地点…";
        queueDetail(row, item);
      });
      tools.append(check);
    }
    const locate = action("地图查看", () => {
      if (preview(p, item.cityId)) {
        previewId = item.poiId;
        dialog.close();
      } else note.textContent = "暂时无法定位，请稍后重试。";
    }, { disabled: !valid });
    const choose = action("加入行程", () => {
      const visits = targets(item.cityId);
      if (!visits.length) {
        note.textContent = "请先安排该城市停留。";
        return;
      }
      const select = el("select", { attrs: { "aria-label": "目标行程和停留" } },
        new Option("请选择行程和停留", ""), visits.map((visit, i) => new Option(visit.label, String(i))));
      const confirm = action("确认加入", () => {
        const visit = visits[select.value];
        if (!visit) return;
        confirm.disabled = select.disabled = choose.disabled = true;
        verify(row, item, fresh => {
          choose.disabled = false;
          note.textContent = add(visit, fresh.place);
        });
      }, { disabled: true });
      select.onchange = () => { confirm.disabled = !select.value; };
      note.replaceChildren(select, confirm);
      select.focus();
    }, { disabled: !valid });
    tools.append(locate, choose, favoriteButton(item, item.cityId, true));
    row.replaceChildren(
      el("strong", { text: p?.name || (unavailable ? "地点不可用" : failed ? "暂时无法核验" : "正在加载景点…") }),
      el("p", { text: [item.city || "城市不可用", p?.category, p?.district, p?.address].filter(Boolean).join(" · ") }),
      tools, note);
  }

  function cachedPlace(id) {
    return details.get(id)?.place;
  }

  return { favoriteButton, setAccount, cachedPlace };
}
