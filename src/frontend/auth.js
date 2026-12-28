import { errorText } from "./api.js";
import { createAccountRecovery } from "./account-recovery.js";
import { el } from "./ui.js";

export function mountAccount({ api, entry, hasChanges, discardChanges, identityChanging, sessionChanged, beforeLogout, onAccount }) {
  let identity;
  let expired = false;
  let submitting = false;
  let loginAction;
  let returnFocus;
  let check;
  let identityRevision = 0;
  let observedOwner, generation;
  const sessions = typeof BroadcastChannel === "function" ? new BroadcastChannel("railflow-session") : null;
  sessions?.addEventListener("message", () => {
    identityRevision++;
    check = undefined;
    sessionChanged?.();
    void refresh();
  });
  const recovery = createAccountRecovery({ expired: (label, trigger) => {
    if (identity && !expired) sessionChanged?.();
    expired = Boolean(identity);
    renderEntry();
    showLogin(undefined, label, trigger);
  } });
  const title = el("h2", { attrs: { id: "auth-title" } });
  const notice = el("p", { attrs: { role: "status", id: "auth-notice" } });
  const account = el("input", { attrs: { name: "account", autocomplete: "username", required: true } });
  const password = el("input", { attrs: {
    name: "password", type: "password", autocomplete: "current-password", required: true,
  } });
  const repeat = el("input", { attrs: {
    name: "confirmPassword", type: "password", autocomplete: "new-password", required: true,
  } });
  const nameHint = el("small", { text: "3～32 个字符，可用汉字、英文字母、数字、下划线和连字符，区分大小写。" });
  const passwordHint = el("small", { text: "至少 8 个字符，最多 72 个 UTF-8 字节，不能全为空白。" });
  const accountField = el("label", { class: "auth-field" }, "账号", account, nameHint);
  const passwordField = el("label", { class: "auth-field" }, "密码", password, passwordHint);
  const repeatField = el("label", { class: "auth-field" }, "确认密码", repeat);
  const confirm = el("input", { attrs: { type: "checkbox" } });
  const confirmField = el("label", {}, confirm, " 放弃当前未保存内容");
  const close = el("button", { class: "button button-secondary", text: "返回", attrs: { type: "button" } });
  const submit = el("button", { class: "button button-primary", attrs: { type: "submit" } });
  const toggle = el("button", { class: "auth-toggle", attrs: { type: "button" } });
  const form = el("form", { attrs: { method: "post" } }, title, notice, accountField, passwordField, repeatField, confirmField,
    el("div", { class: "auth-actions" }, toggle, close, submit));
  const dialog = el("dialog", { class: "auth-dialog", attrs: { "aria-labelledby": "auth-title" } }, form);
  document.body.append(dialog);
  let mode;

  function renderEntry() {
    entry.textContent = expired ? "重新登录" : identity?.account ?? "登录";
    entry.disabled = false;
    onAccount?.(expired ? undefined : identity?.id, expired);
  }

  function confirmDiscard() {
    const switching = identity && account.value.trim() !== identity.account;
    if (mode === "login") submit.textContent = switching ? "登录" : loginAction;
    const needed = mode !== "register" && hasChanges() && (mode === "logout" || switching);
    confirmField.hidden = !needed;
    confirm.required = needed;
    if (!needed) confirm.checked = false;
    return needed;
  }

  function clearError() {
    notice.classList.remove("auth-error");
    for (const input of [account, password, repeat]) {
      input.removeAttribute("aria-invalid");
      input.removeAttribute("aria-describedby");
    }
  }

  function error(input, message) {
    clearError();
    notice.textContent = message;
    notice.hidden = false;
    notice.classList.add("auth-error");
    input.setAttribute("aria-invalid", "true");
    input.setAttribute("aria-describedby", notice.id);
    input.focus();
  }

  function open(nextMode, hint, name = identity?.account ?? "") {
    mode = nextMode;
    clearError();
    const registering = mode === "register";
    const logout = mode === "logout";
    title.textContent = logout ? identity.account : registering ? "注册账号" : expired ? "重新登录" : "登录";
    notice.textContent = hint ?? (expired && !registering ? "当前行程保留在此页。重新登录后可继续。" : "");
    notice.hidden = !notice.textContent;
    submit.textContent = logout ? "退出登录" : registering ? "注册" : loginAction;
    toggle.hidden = logout;
    toggle.textContent = registering ? "返回登录" : "注册账号";
    close.textContent = registering ? "关闭" : "返回";
    accountField.hidden = passwordField.hidden = account.disabled = password.disabled = logout;
    nameHint.hidden = passwordHint.hidden = repeatField.hidden = repeat.disabled = !registering;
    password.autocomplete = registering ? "new-password" : "current-password";
    form.noValidate = registering;
    account.value = logout ? "" : name;
    password.value = repeat.value = "";
    confirm.checked = false;
    confirmDiscard();
    if (!dialog.open) dialog.showModal();
    (logout ? close : account.value && !registering ? password : account).focus();
  }

  function showLogin(hint, label = "登录", trigger = document.activeElement) {
    if (submitting) return;
    if (!dialog.open) returnFocus = trigger;
    loginAction = label;
    open("login", hint);
  }

  function closeDialog() {
    // The native close event can arrive after the same dialog has reopened.
    password.value = repeat.value = "";
    confirm.checked = false;
    const target = returnFocus;
    returnFocus = undefined;
    dialog.close();
    if (target && target !== document.body && !target.disabled && target.getClientRects().length) {
      target.focus();
    } else {
      (entry.getClientRects().length ? entry : document.querySelector("#account-more"))?.focus();
    }
  }

  function dismiss() {
    if (submitting) return;
    recovery.cancel(); // Re-enable the original action before restoring focus.
    closeDialog();
  }

  function refresh() {
    if (check) return check;
    const revision = identityRevision;
    check = api.authSession().then((result) => {
      if (revision !== identityRevision) return result;
      if (result.ok || result.httpStatus === 401) {
        const owner = result.ok ? result.data.id : null;
        if ((observedOwner !== undefined && observedOwner !== owner) ||
            (generation && result.generation && result.generation !== generation)) sessionChanged?.();
        generation = result.generation;
        observedOwner = owner;
      }
      if (result.ok) {
        if (identity && identity.id !== result.data.id) {
          expired = true;
          recovery.expire();
        } else if (!expired) {
          // A login in another tab is not consent to save this tab's visitor draft.
          if (!identity) {
            recovery.cancel();
            if (dialog.open) closeDialog();
          }
          identity = result.data;
          void recovery.signedIn(identity);
        }
      } else if (result.httpStatus === 401 && identity) {
        expired = true;
        recovery.expire();
      }
      renderEntry();
      return result;
    }).finally(() => { if (revision === identityRevision) check = undefined; });
    return check;
  }

  toggle.addEventListener("click", () => {
    if (mode === "register") open("login");
    else open("register", "", identity ? "" : account.value);
  });
  close.addEventListener("click", dismiss);
  dialog.addEventListener("cancel", (event) => {
    event.preventDefault();
    dismiss();
  });
  account.addEventListener("input", confirmDiscard);
  async function register() {
    const name = account.value.replace(/^\p{White_Space}+|(?<!\p{White_Space})\p{White_Space}+$/gu, "");
    if (!name) return error(account, "请输入账号");
    if (!/^(?:[a-zA-Z0-9_-]|(?=\p{L})\p{Script=Han}){3,32}$/u.test(name)) {
      return error(account, "账号需为 3～32 个字符，请检查长度和可用字符。");
    }
    if (!/\P{White_Space}/u.test(password.value)) return error(password, "密码不能为空或全为空白");
    if (new TextEncoder().encode(password.value).length > 72) return error(password, "密码不能超过 72 个 UTF-8 字节");
    if ([...password.value].length < 8) return error(password, "密码至少需要 8 个字符");
    if (password.value !== repeat.value) return error(repeat, "两次输入的密码不一致");

    clearError();
    notice.hidden = true;
    submitting = close.disabled = submit.disabled = toggle.disabled = true;
    account.readOnly = password.readOnly = repeat.readOnly = true;
    submit.textContent = "注册中…";
    try {
      const result = await api.authRegister(name, password.value);
      if (!dialog.open || mode !== "register") return;
      if (result.ok) {
        open("login", "注册成功，请输入密码登录。", result.data.account);
      } else if (result.error?.code === "ACCOUNT_EXISTS") {
        error(account, "账号已存在，请更换账号或返回登录");
      } else if (result.error?.code === "VALIDATION_FAILED") {
        error(account, "请检查账号和密码是否符合要求");
      } else {
        error(account, result.httpStatus === 403 ? "当前无法注册，请确认登录状态和访问权限。" : "注册失败，请稍后再试。");
      }
    } finally {
      password.value = repeat.value = "";
      submitting = close.disabled = submit.disabled = toggle.disabled = false;
      account.readOnly = password.readOnly = repeat.readOnly = false;
      if (mode === "register") submit.textContent = "注册";
    }
  }

  form.addEventListener("submit", async (event) => {
    event.preventDefault();
    if (submitting || (confirmDiscard() && !confirm.checked)) return;
    if (mode === "register") return register();
    const loggingIn = mode === "login";
    const name = account.value.trim();
    if (loggingIn && !name) {
      notice.textContent = "请输入账号";
      notice.hidden = false;
      account.focus();
      return;
    }
    submitting = close.disabled = submit.disabled = toggle.disabled = true;
    identityRevision++;
    check = undefined;
    account.readOnly = password.readOnly = true;
    if (!loggingIn || (identity && name !== identity.account)) identityChanging();
    try {
      const result = loggingIn ? await api.authLogin(name, password.value) : await api.authLogout();
      password.value = "";
      if (!result.ok && (loggingIn || result.httpStatus !== 401)) {
        notice.textContent = errorText(result.error);
        notice.hidden = false;
        (loggingIn ? password : submit).focus();
        return;
      }
      // A successful login rotates the Session even for a visitor or the same account.
      sessionChanged?.();
      sessions?.postMessage("rotated");
      observedOwner = loggingIn ? result.data.id : null;
      generation = undefined;
      if (!loggingIn || (identity && identity.id !== result.data.id)) {
        discardChanges();
        recovery.clear();
      }
      identity = loggingIn ? result.data : undefined;
      expired = false;
      renderEntry();
      closeDialog();
      if (identity) void recovery.signedIn(identity);
      else await refresh(); // Establish a fresh visitor session for cancellable rail requests.
    } finally {
      submitting = close.disabled = submit.disabled = toggle.disabled = false;
      account.readOnly = password.readOnly = false;
    }
  });
  entry.addEventListener("click", async () => {
    const result = await refresh();
    if (identity && !expired) {
      const owner = identity;
      const proceed = () => {
        if (identity?.id === owner.id && !expired) open("logout");
      };
      if (beforeLogout) beforeLogout(proceed);
      else proceed();
    }
    else showLogin(result.ok || result.httpStatus === 401 ? undefined : errorText(result.error), "登录", entry);
  });
  window.addEventListener("focus", () => {
    if (!submitting && !dialog.open) void refresh();
  });

  function expireSession() {
    sessionChanged?.();
    expired = Boolean(identity);
    recovery.expire();
    renderEntry();
  }

  return { ready: refresh(), refresh, protectedAction: recovery.run, showLogin, expireSession };
}
