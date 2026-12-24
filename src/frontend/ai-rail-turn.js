import { requireAiResponse } from "./ai-turn.js";

export function requestAiRailTurn(api, turn, request) {
  const { id: requestId, routeVersion: itineraryVersion } = turn.state;
  return turn.runBatch("rail", async (signal, budget) => {
    const notifyCancellation = () => queueMicrotask(() => {
      // The turn records its terminal state after aborting the transport.
      const { status, reason } = turn.state;
      if (status === "cancelled" && (reason === "user_cancelled" || reason === "route_changed")) {
        void api.cancelAiRailTurn(requestId, reason);
      }
    });
    signal.addEventListener("abort", notifyCancellation, { once: true });
    try {
      const { live, ...dispatch } = request;
      const body = { requestId, itineraryVersion, ...dispatch, ...budget };
      return requireAiResponse(await api.aiRailTurn(live ? { turn:body, ...live } : body, signal));
    } finally {
      signal.removeEventListener("abort", notifyCancellation);
    }
  });
}
