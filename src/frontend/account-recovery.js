export function createAccountRecovery({ expired }) {
  let account;
  let pending;
  let needsLogin = false;
  let revision = 0;

  function requireLogin() {
    needsLogin = true;
    expired();
  }

  return {
    async run({ snapshot, currentSnapshot, send, complete }) {
      if (!account || needsLogin) {
        pending = { owner: account?.id, snapshot, currentSnapshot, send, complete };
        requireLogin();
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
      pending = { owner, snapshot, currentSnapshot, send, complete };
      requireLogin();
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
      if (!action || (action.owner !== undefined && action.owner !== identity.id)
          || action.snapshot !== action.currentSnapshot()) return;
      const result = await action.send(action.snapshot, identity.id);
      if (revision !== started) return;
      if (result.httpStatus === 401) requireLogin();
      action.complete(result);
    },
  };
}
