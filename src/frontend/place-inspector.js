import { el } from "./ui.js";

export function createPlaceInspector({ api, favorites, cities }) {
  const cache = new Map();
  const panel = el("aside", { class: "place-inspector", attrs: { "aria-label": "地图地点详情", hidden: true } });
  const close = () => inspect(null);
  const dismiss = el("button", { text: "×", attrs: { type: "button", "aria-label": "关闭地点详情" }, on: { click: close } });
  const title = el("strong");
  const content = el("div", { attrs: { "aria-live": "polite" } });
  panel.append(dismiss, title, content);
  document.body.append(panel);
  let current;

  function position() {
    if (!current) return;
    const { x, y } = current;
    const { offsetWidth: w, offsetHeight: h } = panel;
    panel.style.left = Math.max(8, Math.min(innerWidth - w - 8, x + w + 20 < innerWidth ? x + 12 : x - w - 12)) + "px";
    panel.style.top = Math.max(8, Math.min(innerHeight - h - 8, y - 32)) + "px";
  }
  new ResizeObserver(position).observe(panel);
  window.addEventListener("resize", close);
  document.addEventListener("keydown", e => {
    if (current && e.key === "Escape" && !document.querySelector("dialog[open]")) close();
  });

  function detail(id, retry) {
    const known = !retry && !cache.has(id) && favorites.cachedPlace(id);
    if (known) return Promise.resolve({ ok: true, data: known });
    if (!cache.has(id)) {
      const request = api.placeDetail(id).catch(() => ({ ok: false }));
      cache.set(id, request);
      request.then(result => {
        if ((!result.ok || !result.data) && cache.get(id) === request) cache.delete(id);
      });
    }
    return cache.get(id);
  }

  async function inspect(hit, retry = false) {
    current = hit;
    panel.hidden = !hit;
    if (!hit) {
      title.textContent = "";
      content.replaceChildren();
      return;
    }
    title.textContent = hit.name;
    content.textContent = "正在查询地点…";
    position();
    const result = await detail(hit.id, retry);
    if (current !== hit) return;
    const p = result.data;
    // Both sources use GCJ-02. Allow minor differences in label placement only
    // after exact ID matching. Never search by radius or substitute another ID.
    if (!result.ok || p?.poiId !== hit.id || !p.name || !p.city ||
        !Number.isFinite(p.longitude) || !Number.isFinite(p.latitude) ||
        !(hit.lnglat.distance([p.longitude, p.latitude]) <= 100)) {
      cache.delete(hit.id);
      content.textContent = result.error?.message || (result.ok ? "地点暂不可用" : "地点查询失败");
      content.append(el("button", { class: "button button-secondary", text: "重试",
        on: { click: () => inspect({ ...hit }, true) } }));
      return;
    }
    const matches = [...cities.values()].filter(c => c.name.replace(/市$/, "") === p.city.replace(/市$/, ""));
    title.textContent = p.name;
    const category = [...new Set(p.category?.split(";").filter(Boolean))].join(" · ");
    content.replaceChildren(
      el("p", { text: category || "暂无类别" }),
      el("p", { text: p.city + " · " + (p.district || "暂无行政区") }),
      el("p", { text: p.address || "暂无详细地址" }),
      favorites.favoriteButton(p, matches.length === 1 ? matches[0].cityId : null)
    );
    if (matches.length !== 1) content.append(el("small", { text: "暂时无法匹配城市，无法新增收藏。" }));
    position();
  }
  inspect.reset = () => { cache.clear(); close(); };
  return inspect;
}
