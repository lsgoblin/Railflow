import { el, createButton } from "./ui.js";

const $ = id => document.getElementById(id);
const label = item => item?.title || "新会话";
const action = (label, onClick) => createButton({ label, onClick });
const date = new Intl.DateTimeFormat("zh-CN", { timeZone: "Asia/Shanghai", dateStyle: "medium", timeStyle: "short" });

export function mountHistory({ clear, restore, stop, sync, recheck }) {
  const drawer = $("chat-drawer"), trigger = $("chat-history"), search = $("chat-search");
  const notice = $("chat-notice"), alert = $("chat-alert"), list = $("chat-list"), title = $("chat-title");
  let owner, item, epoch = 0, listing = 0, timer, loading = false, recovering = false;

  function select(next) {
    item = next;
    title.title = title.textContent = label(next);
  }
  function reset() {
    ++epoch;
    ++listing;
    owner = undefined;
    trigger.parentElement.hidden = false;
    loading = false;
    clearTimeout(timer);
    drawer.close();
    search.value = notice.textContent = alert.textContent = "";
    list.replaceChildren();
    select();
    clear();
  }
  async function request(path, method = "GET", body) {
    const response = await fetch(`/api/agent/chats${path}`, {
      method, credentials: "same-origin", cache: "no-store", mode: "same-origin", redirect: "error",
      headers: { "X-RailFlow-Account": owner, "Content-Type": "application/json" }, body: JSON.stringify(body),
    });
    if (response.ok) recovering = false;
    if (response.status === 204) return;
    const value = await response.json().catch(() => null);
    if (!response.ok) throw Object.assign(new Error(value?.error?.message), { status: response.status });
    if (!value) throw new Error("无法读取会话，请重试。");
    return value;
  }
  function error(e, id) {
    if (e.status === 401) {
      reset();
      if (!recovering) {
        recovering = true;
        void recheck();
      }
    } else if (e.status === 404 && id && item?.id === id) {
      clear();
      select();
    }
    (drawer.open ? notice : alert).textContent = e.status === 401 ? "身份已变化，请重新打开旅行智能体。"
      : e.status === 404 ? "会话已删除或失效，请重新选择。" : e.status ? e.message : "无法读取会话，请重试。";
  }
  async function change(load, before) {
    if (loading || !owner) return;
    if (!before) stop();
    const mine = ++epoch;
    loading = true;
    sync();
    alert.textContent = "";
    try {
      const page = await load();
      if (mine !== epoch || !page) return;
      if (before && item?.version !== page.item.version) throw Object.assign(new Error("会话已修改，请重新打开。"), { status: 409 });
      if (!before) {
        clear();
        select(page.item);
        drawer.close();
      }
      const seq = page.messages[0]?.seq;
      restore(page, before, page.more ? action("查看更早的消息", () => open(page.item.id, seq)) : null);
    } catch (e) {
      if (mine !== epoch) return;
      if (e.status === 404) { clear(); select(); }
      error(e);
    } finally {
      if (mine === epoch) { loading = false; sync(); }
    }
  }
  function open(id, before) {
    return change(() => request(`/${id}${before ? `?before=${before}` : ""}`), before);
  }
  function identify(account) {
    const next = account || "guest";
    if (owner === next) return;
    reset();
    owner = next;
    void change(async () => {
      const mine = epoch;
      // An older Pi acceptance jar may serve this same static directory. It has turns but no chat store.
      const data = await request("").catch(e => {
        if (e.status !== 404) throw e;
        if (mine === epoch) trigger.parentElement.hidden = true;
        return { items: [] };
      });
      const { current, items } = data;
      if (mine !== epoch || !items.length) return;
      if (current) {
        try { return await request(`/${current}`); }
        catch (e) { if (e.status !== 404 || mine !== epoch) throw e; }
      }
      return request(`/${items[0].id}`);
    });
  }
  async function edit(row, remove) {
    const mine = epoch;
    try {
      if (remove) {
        if (!confirm(`删除“${label(row)}”及全部消息？已保存的行程不会删除。`)) return;
        await request(`/${row.id}?baseVersion=${row.version}`, "DELETE");
        if (mine !== epoch) return;
        if (item?.id === row.id) { clear(); select(); }
      } else {
        const value = prompt("会话名称（最多 80 个字符）", label(row))?.trim();
        if (!value) return;
        if (value.length > 80) { notice.textContent = "名称过长，请缩短后重试。"; return; }
        const next = await request(`/${row.id}`, "PATCH", { title: value, baseVersion: row.version });
        if (mine !== epoch) return;
        if (item?.id === row.id) select(next);
      }
      await show();
      search.focus();
    } catch (e) { if (mine === epoch) error(e, row.id); }
  }
  async function show(offset = 0) {
    const mine = ++listing;
    const q = search.value.trim();
    notice.textContent = "正在读取…";
    if (!offset) list.replaceChildren();
    try {
      const { items, more } = await request(`?q=${encodeURIComponent(q)}&offset=${offset}`);
      if (mine !== listing || !drawer.open) return;
      list.querySelector(".chat-more")?.remove();
      for (const row of items) {
        const button = action(label(row), () => open(row.id));
        button.append(el("small", { text: date.format(row.updatedAt) }));
        if (row.id === item?.id) button.setAttribute("aria-current", "true");
        list.append(el("div", { class: "chat-line" }, button,
          action("改名", () => edit(row, false)), action("删除", () => edit(row, true))));
      }
      notice.textContent = !list.childElementCount ? (q ? "没有匹配的会话" : "还没有会话，发送消息即可开始。")
        : owner === "guest" ? "访客会话仅在本次访问期间保留，登录后不迁移。" : "按最近活动排列";
      if (more) {
        const next = action("更多会话", () => show(offset + items.length));
        next.classList.add("chat-more");
        list.append(next);
      }
    } catch (e) { if (mine === listing) error(e); }
  }
  trigger.onclick = () => {
    search.value = "";
    drawer.showModal();
    void show();
  };
  drawer.onclose = () => {
    if (drawer.open) return;
    ++listing;
    clearTimeout(timer);
    trigger.focus();
  };
  $("chat-close").onclick = () => { drawer.close(); trigger.focus(); };
  $("chat-new").onclick = () => change(async () => ({ item: await request("", "POST"), messages: [] }));
  search.oninput = () => { ++listing; clearTimeout(timer); timer = setTimeout(show, 200); };
  return { reset, identify, select, request, error, get owner() { return owner; }, get item() { return item; },
    get busy() { return loading || !owner; } };
}
