import { requireAiResponse } from "./ai-turn.js";

export function requestAiRailTurn(api, turn, { operation, boundary, primary, continueWhen, alternatives }) {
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
      return requireAiResponse(await api.aiRailTurn({
        requestId, itineraryVersion, operation, boundary, primary, continueWhen, alternatives, ...budget,
      }, signal));
    } finally {
      signal.removeEventListener("abort", notifyCancellation);
    }
  });
}
