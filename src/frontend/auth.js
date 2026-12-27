import { errorText } from "./api.js";
import { createAccountRecovery } from "./account-recovery.js";
import { el } from "./ui.js";

export function mountAccount({ api, entry, hasChanges, discardChanges, identityChanging, sessionChanged, beforeLogout, onAccount }) {
  let identity;
  let expired = false;
  let submitting = false;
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
  const recovery = createAccountRecovery({ expired: (label) => {
    if (identity && !expired) sessionChanged?.();
    expired = Boolean(identity);
    renderEntry();
    showLogin();
    if (label) submit.textContent = label;
  } });
  const title = el("h2", { attrs: { id: "auth-title" } });
  const notice = el("p", { attrs: { role: "status" } });
  const account = el("input", { attrs: { name: "account", autocomplete: "username", required: true } });
  const password = el("input", { attrs: {
    name: "password", type: "password", autocomplete: "current-password", required: true,
  } });
  const accountField = el("label", { class: "auth-field" }, "账号", account);
  const passwordField = el("label", { class: "auth-field" }, "密码", password);
  const confirm = el("input", { attrs: { type: "checkbox" } });
  const confirmField = el("label", {}, confirm, " 放弃当前未保存内容");
  const close = el("button", { class: "button button-secondary", text: "返回", attrs: { type: "button" } });
  const submit = el("button", { class: "button button-primary", attrs: { type: "submit" } });
  const form = el("form", {}, title, notice, accountField, passwordField, confirmField,
    el("div", { class: "auth-actions" }, close, submit));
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
    const needed = hasChanges() && (mode === "logout" || switching);
    confirmField.hidden = !needed;
    confirm.required = needed;
    if (!needed) confirm.checked = false;
    return needed;
  }

  function open(nextMode, hint) {
    mode = nextMode;
    const loggingIn = mode === "login";
    title.textContent = loggingIn ? (expired ? "重新登录" : "登录") : identity.account;
    notice.textContent = hint ?? (expired ? "当前行程保留在此页。重新登录后可继续。" : "");
    notice.hidden = !notice.textContent;
    submit.textContent = loggingIn ? "登录" : "退出登录";
    accountField.hidden = passwordField.hidden = !loggingIn;
    account.disabled = password.disabled = !loggingIn;
    account.value = loggingIn ? identity?.account ?? "" : "";
    password.value = "";
    confirm.checked = false;
    confirmDiscard();
    if (!dialog.open) dialog.showModal();
    (loggingIn ? (account.value ? password : account) : close).focus();
  }

  function showLogin(hint) {
    if (!submitting) open("login", hint);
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

  close.addEventListener("click", () => dialog.close());
  dialog.addEventListener("cancel", (event) => {
    if (submitting) event.preventDefault();
  });
  dialog.addEventListener("close", () => {
    if (!dialog.open) recovery.cancel();
    password.value = "";
    confirm.checked = false;
    entry.focus();
  });
  account.addEventListener("input", confirmDiscard);
  form.addEventListener("submit", async (event) => {
    event.preventDefault();
    if (submitting || (confirmDiscard() && !confirm.checked)) return;
    const loggingIn = mode === "login";
    const name = account.value.trim();
    if (loggingIn && !name) {
      notice.textContent = "请输入账号";
      notice.hidden = false;
      account.focus();
      return;
    }
    submitting = close.disabled = submit.disabled = true;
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
      dialog.close();
      if (identity) void recovery.signedIn(identity);
      else await refresh(); // Establish a fresh visitor session for cancellable rail requests.
    } finally {
      submitting = close.disabled = submit.disabled = false;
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
    else showLogin(result.ok || result.httpStatus === 401 ? undefined : errorText(result.error));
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
