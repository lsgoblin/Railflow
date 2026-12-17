/* 共享 UI 原语：DOM 构造、按钮、模态、格式化。
 * 只负责表现与无障碍行为，不包含铁路业务规则。
 */

const FOCUSABLE = [
  "a[href]",
  "button:not(:disabled)",
  "input:not(:disabled)",
  "select:not(:disabled)",
  "textarea:not(:disabled)",
  "[tabindex]:not([tabindex='-1'])",
].join(",");

export const ICONS = {
  close:
    '<svg viewBox="0 0 24 24" aria-hidden="true" focusable="false"><path d="M6 6l12 12M18 6L6 18" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"></path></svg>',
  spark:
    '<svg viewBox="0 0 24 24" aria-hidden="true" focusable="false"><path d="M12 3l1.7 4.6L18 9.3l-4.3 1.7L12 15.6l-1.7-4.6L6 9.3l4.3-1.7L12 3z" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linejoin="round"></path><path d="M18.5 15.5l.8 2.2 2.2.8-2.2.8-.8 2.2-.8-2.2-2.2-.8 2.2-.8.8-2.2z" fill="none" stroke="currentColor" stroke-width="1.6" stroke-linejoin="round"></path></svg>',
  arrowUp:
    '<svg viewBox="0 0 24 24" aria-hidden="true" focusable="false"><path d="M12 19V5M6 11l6-6 6 6" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"></path></svg>',
  arrowDown:
    '<svg viewBox="0 0 24 24" aria-hidden="true" focusable="false"><path d="M12 5v14M6 13l6 6 6-6" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"></path></svg>',
  trash:
    '<svg viewBox="0 0 24 24" aria-hidden="true" focusable="false"><path d="M4 7h16M9 7V4h6v3M6 7l1 13h10l1-13" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"></path></svg>',
  train:
    '<svg viewBox="0 0 24 24" aria-hidden="true" focusable="false"><rect x="5" y="3" width="14" height="13" rx="3" fill="none" stroke="currentColor" stroke-width="2"></rect><path d="M8 8h8M9 16l-2 4M15 16l2 4M9 20h6" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"></path></svg>',
};

export function el(tag, props = {}, ...children) {
  const node = document.createElement(tag);
  if (props.class) node.className = props.class;
  if (props.text !== undefined) node.textContent = props.text;
  if (props.html !== undefined) node.innerHTML = props.html;
  if (props.attrs) {
    for (const [key, value] of Object.entries(props.attrs)) {
      if (value === null || value === undefined || value === false) continue;
      node.setAttribute(key, value === true ? "" : String(value));
    }
  }
  if (props.dataset) {
    for (const [key, value] of Object.entries(props.dataset)) {
      if (value !== undefined && value !== null) node.dataset[key] = String(value);
    }
  }
  if (props.on) {
    for (const [event, handler] of Object.entries(props.on)) {
      node.addEventListener(event, handler);
    }
  }
  for (const child of children.flat()) {
    if (child === null || child === undefined || child === false) continue;
    node.append(typeof child === "string" ? document.createTextNode(child) : child);
  }
  return node;
}

export function createButton({ label, variant = "secondary", disabled, ariaLabel, attrs, onClick }) {
  return el("button", {
    class: `button button-${variant}`,
    attrs: {
      type: "button",
      "aria-label": ariaLabel,
      disabled,
      "aria-disabled": disabled ? "true" : null,
      ...attrs,
    },
    on: onClick ? { click: onClick } : null,
  }, label ? el("span", { text: label }) : null);
}

/* ---------- 模态 ---------- */

let activeModal = null;

export function openModal(options = {}) {
  closeModal({ restoreFocus: false });
  const root = document.getElementById("modal-root");
  const titleId = `modal-title-${Date.now().toString(36)}`;
  const descId = options.description ? `modal-desc-${Date.now().toString(36)}` : null;
  const previousFocus = options.previousFocus ?? document.activeElement;

  const title = el("h2", { class: "modal-title", attrs: { id: titleId }, text: options.title ?? "" });
  const head = el(
    "div",
    { class: "modal-head" },
    el(
      "div",
      {},
      title,
      options.description ? el("p", { class: "modal-title-desc", attrs: { id: descId }, text: options.description }) : null
    ),
    el("button", {
      class: "icon-button",
      attrs: { type: "button", "aria-label": "关闭", title: "关闭" },
      on: { click: () => closeModal() },
    }, el("span", { class: "icon", html: ICONS.close, attrs: { "aria-hidden": "true" } }))
  );
  const body = el("div", { class: "modal-body" }, options.body ?? "");
  const foot = el("div", { class: "modal-foot" });
  for (const action of options.actions ?? []) {
    const button = createButton({
      variant: action.variant ?? "secondary",
      label: action.label,
      onClick: () => {
        const result = action.onClick?.();
        if (action.close !== false && result !== false) closeModal();
      },
    });
    foot.append(button);
  }
  const modal = el(
    "div",
    {
      class: "modal",
      attrs: {
        role: "dialog",
        "aria-modal": "true",
        "aria-labelledby": titleId,
        "aria-describedby": descId,
      },
      dataset: { size: options.size ?? "normal" },
    },
    head,
    body,
    foot
  );
  const backdrop = el("div", { class: "modal-backdrop" }, modal);
  backdrop.addEventListener("pointerdown", (event) => {
    if (event.target === backdrop) closeModal();
  });
  modal.addEventListener("keydown", (event) => {
    if (event.key === "Escape") {
      event.preventDefault();
      closeModal();
      return;
    }
    if (event.key !== "Tab") return;
    const focusables = [...modal.querySelectorAll(FOCUSABLE)].filter((node) => node.offsetParent !== null);
    if (!focusables.length) return;
    const first = focusables[0];
    const last = focusables[focusables.length - 1];
    if (event.shiftKey && (document.activeElement === first || !modal.contains(document.activeElement))) {
      event.preventDefault();
      last.focus();
    } else if (!event.shiftKey && document.activeElement === last) {
      event.preventDefault();
      first.focus();
    }
  });
  root.append(backdrop);
  document.body.classList.add("modal-open");

  const initial = options.initialFocus ?? modal.querySelector(FOCUSABLE);
  initial?.focus({ preventScroll: true });
  activeModal = { backdrop, modal, previousFocus };
  return {
    close: () => closeModal(),
    modal,
    body,
  };
}

export function closeModal({ restoreFocus = true } = {}) {
  if (!activeModal) return;
  const { backdrop, previousFocus } = activeModal;
  activeModal = null;
  backdrop.remove();
  document.body.classList.remove("modal-open");
  if (restoreFocus && previousFocus instanceof HTMLElement) previousFocus.focus({ preventScroll: true });
}


/* ---------- 格式化（仅展示，不做业务推导） ---------- */

export function formatDuration(minutes) {
  if (minutes === null || minutes === undefined) return "未知";
  const total = Number(minutes);
  if (!Number.isFinite(total) || total < 0) return "未知";
  const hours = Math.floor(total / 60);
  const mins = total % 60;
  if (hours === 0) return `${mins} 分`;
  if (mins === 0) return `${hours} 小时`;
  return `${hours} 小时 ${mins} 分`;
}

export function formatDayOffset(offset) {
  if (!offset) return "";
  return `+${offset} 天`;
}
