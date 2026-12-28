export function createAccountRecovery({ expired }) {
  let account;
  let pending;
  let needsLogin = false;
  let revision = 0;

  function requireLogin(label, trigger) {
    needsLogin = true;
    expired(label, trigger);
  }

  return {
    cancel() {
      pending?.cancel?.();
      pending = undefined;
    },

    async run({ snapshot, currentSnapshot, send, complete, cancel, label, trigger }) {
      if (!account || needsLogin) {
        pending = { owner: account?.id, snapshot, currentSnapshot, send, complete, cancel };
        requireLogin(label, trigger);
        return;
      }
      const owner = account.id;
      const started = revision;
      const result = await send(snapshot, owner);
      if (revision !== started) return;
      if (result.httpStatus !== 401) {
        complete(result);
        return;
      }
      pending = { owner, snapshot, currentSnapshot, send, complete, cancel };
      requireLogin(label, trigger);
    },

    expire() {
      needsLogin = true;
    },

    clear() {
      revision++;
      account = undefined;
      pending = undefined;
      needsLogin = false;
    },

    async signedIn(identity) {
      const action = pending;
      if (account?.id !== identity.id) revision++;
      const started = revision;
      account = identity;
      pending = undefined;
      needsLogin = false;
      if (!action) return;
      if ((action.owner !== undefined && action.owner !== identity.id)
          || action.snapshot !== action.currentSnapshot()) return action.cancel?.();
      const result = await action.send(action.snapshot, identity.id);
      if (revision !== started) return;
      if (result.httpStatus === 401) requireLogin();
      action.complete(result);
    },
  };
}
