package com.railflow.ai;

import java.util.function.IntFunction;

/** Chooses the next action from an already validated tool receipt and the confirmed turn scope. */
final class AiRailDecision {
    enum Action { CONTINUE, ASK, PREVIEW, EXPLAIN, APPLY, END }

    record Decision(Action action, String reason) {}

    record RailResult<R>(R receipt, String outcome, String railCallOutcome) {}

    record Result<Q, R>(Q authorizedRequest, R receipt, Decision decision, int planIndex) {}

    private AiRailDecision() {}

    static <Q, R> Result<Q, R> run(String operation, String boundary, boolean continueOnNoMatch,
                                  int authorizedPlanCount, IntFunction<Q> authorizedRequest,
                                  IntFunction<RailResult<R>> plan, Runnable checkActive) {
        if (authorizedPlanCount < 1 || !validScope(operation, boundary)) {
            throw new IllegalArgumentException("A confirmed rail operation and an authorized first query are required");
        }
        for (int index = 0; ; index++) {
            checkActive.run();
            Q request = authorizedRequest.apply(index);
            RailResult<R> result = plan.apply(index);
            checkActive.run();
            Decision decision = afterRailPlan(result.outcome(), result.railCallOutcome(), operation, boundary,
                    continueOnNoMatch, index + 1 < authorizedPlanCount, index);
            if (decision.action() != Action.CONTINUE) {
                return new Result<>(request, result.receipt(), decision, index);
            }
        }
    }

    // Advice can choose a follow-up question about an incomplete result. The rule supplies the reason and scope.
    static Decision withAdvice(Decision decision, String advice) {
        if (decision.action() == Action.EXPLAIN && "ASK".equals(advice)) {
            return new Decision(Action.ASK, decision.reason());
        }
        return decision;
    }

    static Decision afterRailPlan(String outcome, String railCallOutcome, String operation, String boundary,
                                  boolean continueOnNoMatch, boolean hasAuthorizedAlternative, int planIndex) {
        if (outcome == null || !validScope(operation, boundary)) {
            return new Decision(Action.END, "invalid_receipt");
        }
        return switch (outcome) {
            case "COMPLETE" -> !"COMPLETE".equals(railCallOutcome) ? new Decision(Action.END, "invalid_receipt")
                    : new Decision("QUERY_ONLY".equals(boundary) ? Action.PREVIEW : Action.APPLY, "goal_reached");
            case "NO_MATCH" -> {
                if (!"NO_MATCH".equals(railCallOutcome)) yield new Decision(Action.END, "invalid_receipt");
                if (continueOnNoMatch && hasAuthorizedAlternative) yield new Decision(Action.CONTINUE, null);
                if (planIndex > 0) yield new Decision(Action.END, "alternatives_exhausted");
                yield new Decision(Action.ASK, "no_match");
            }
            case "PARTIAL" -> new Decision(Action.EXPLAIN, "partial_result");
            case "GEOMETRY_MISSING" -> new Decision(Action.EXPLAIN, "geometry_missing");
            case "UNCONNECTABLE" -> new Decision(Action.EXPLAIN, "no_connection");
            case "DATE_OUTSIDE_COVERAGE" -> new Decision(Action.EXPLAIN, "date_outside_coverage");
            case "TIMEOUT" -> new Decision(Action.END, "service_timeout");
            case "SERVICE_FAILURE" -> new Decision(Action.END, "service_error");
            case "INVALID_ARGUMENT" -> new Decision(Action.END, "invalid_argument");
            default -> new Decision(Action.END, "invalid_receipt");
        };
    }

    private static boolean validScope(String operation, String boundary) {
        if (operation == null) return false;
        return switch (operation) {
            case "CREATE", "MODIFY" -> "ITINERARY_CHANGE".equals(boundary) || "QUERY_ONLY".equals(boundary);
            case "QUERY", "COMPARE" -> "QUERY_ONLY".equals(boundary);
            default -> false;
        };
    }
}
