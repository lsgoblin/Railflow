package com.railflow.ai;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.railflow.ai.AiRailDecision.Action;
import com.railflow.common.ApiException;
import com.railflow.common.ErrorCode;
import com.railflow.rail.AiRailTools;
import com.railflow.rail.AiRailTools.Alternative;
import com.railflow.rail.AiRailTools.Boundary;
import com.railflow.rail.AiRailTools.Call;
import com.railflow.rail.AiRailTools.ContinueWhen;
import com.railflow.rail.AiRailTools.Operation;
import com.railflow.rail.AiRailTools.Receipt;
import com.railflow.rail.AiRailTools.Tool;
import com.railflow.rail.AiRailTools.Turn;
import com.railflow.rail.CityPlanner.Request;
import com.railflow.rail.CityPlanner.Plan;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.LongSupplier;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

@Service
@Profile("web")
final class AiRailTurnService {
    private final AiRailTools tools;

    AiRailTurnService(AiRailTools tools) {
        this.tools = tools;
    }

    record AuthorizedTurn(String requestId, long itineraryVersion, Operation operation, Boundary boundary,
                          Request primary, ContinueWhen continueWhen, List<Alternative> alternatives,
                          Integer targetTrip, String preference) {
        AuthorizedTurn(String requestId, long itineraryVersion, Operation operation, Boundary boundary,
                       Request primary, ContinueWhen continueWhen, List<Alternative> alternatives) {
            this(requestId, itineraryVersion, operation, boundary, primary, continueWhen, alternatives, null, null);
        }
    }

    record Result(String requestId, int dispatchedCalls, Request request, Receipt receipt,
                  Action action, String reason, List<Call> calls,
                  @JsonInclude(JsonInclude.Include.NON_NULL) Integer targetTrip,
                  @JsonInclude(JsonInclude.Include.NON_NULL) String recommendation) {}

    @FunctionalInterface
    interface Advisor {
        String action(Receipt receipt, Instant deadline, Runnable beforeDispatch, Runnable checkActive);
    }

    @FunctionalInterface
    interface Recommender {
        Recommendation recommend(String preference, List<Plan> candidates, Instant deadline,
                                 Runnable beforeDispatch, Runnable checkActive);
    }

    record Recommendation(int candidate, String text) {}

    Result execute(AuthorizedTurn scope, LongSupplier currentVersion, AiRailTurnBudget budget, Advisor advisor) {
        return execute(scope, currentVersion, budget, advisor, null);
    }

    Result execute(AuthorizedTurn scope, LongSupplier currentVersion, AiRailTurnBudget budget, Advisor advisor,
                   Recommender recommender) {
        var executing = new AtomicReference<Turn>();
        Runnable checkCurrent = () -> {
            budget.checkActive();
            if (currentVersion.getAsLong() != scope.itineraryVersion()) {
                throw new ApiException(ErrorCode.AI_ITINERARY_VERSION_MISMATCH);
            }
        };
        var turn = tools.open(scope.requestId(), scope.itineraryVersion(), scope.operation(), scope.boundary(),
                scope.primary().datasetVersion(), Set.of(), currentVersion, budget::checkActive,
                tool -> budget.assertCanDispatch(executing.get().calls().size()));
        executing.set(turn);
        var recommendation = new AtomicReference<Recommendation>();

        try {
            turn.authorizeRail(scope.primary(), scope.continueWhen(), scope.alternatives());
            var result = AiRailDecision.run(scope.operation().name(), scope.boundary().name(),
                    scope.continueWhen() == ContinueWhen.NO_MATCH, turn.authorizedRailQueryCount(),
                    turn::railRequestForDispatch, index -> observe(turn.plan(index,
                            recommender == null || scope.preference() == null ||
                                    budget.remainingCalls(turn.calls().size()) < 3 ? null : candidates -> {
                                int geometryCalls = candidates.stream().mapToInt(candidate -> candidate.legs().stream()
                                        .mapToInt(leg -> leg.trains().size()).sum()).max().orElseThrow();
                                if (budget.remainingCalls(turn.calls().size()) <= geometryCalls) return 0;
                                try {
                                    Recommendation choice = recommender.recommend(scope.preference(), candidates,
                                            budget.deadline(), () -> {
                                                checkCurrent.run();
                                                budget.beforeModelDispatch(turn.calls().size());
                                            }, checkCurrent);
                                    recommendation.set(choice);
                                    return choice.candidate();
                                } catch (ApiException ex) {
                                    if (!optionalModelFailure(ex)) throw ex;
                                    return 0;
                                }
                            })), checkCurrent);
            var decision = result.decision();
            if (decision.action() == Action.EXPLAIN && advisor != null && budget.remainingCalls(turn.calls().size()) > 0) {
                try {
                    String advice = advisor.action(result.receipt(), budget.deadline(), () -> {
                        checkCurrent.run();
                        budget.beforeModelDispatch(turn.calls().size());
                    }, checkCurrent);
                    decision = AiRailDecision.withAdvice(decision, advice);
                } catch (ApiException ex) {
                    if (!optionalModelFailure(ex)) throw ex;
                }
                checkCurrent.run();
            }
            List<Call> calls = turn.calls();
            Recommendation choice = recommendation.get();
            String proof = choice != null && (decision.action() == Action.APPLY || decision.action() == Action.PREVIEW)
                    ? choice.text() : null;
            return new Result(scope.requestId(), budget.dispatchedCalls(calls.size()), result.authorizedRequest(),
                    result.receipt(), decision.action(), decision.reason(), calls, scope.targetTrip(), proof);
        } catch (AiRailTurnBudget.Stopped stopped) {
            return stopped(scope, budget, turn, stopped.getMessage());
        } catch (ApiException ex) {
            if (ex.code() != ErrorCode.AI_ITINERARY_VERSION_MISMATCH) throw ex;
            return stopped(scope, budget, turn, "route_changed");
        }
    }

    private static boolean optionalModelFailure(ApiException ex) {
        return switch (ex.code()) {
            case AI_TIMEOUT, AI_UNAVAILABLE, AI_NOT_CONFIGURED, AI_BUSY, AI_INVALID_RESPONSE -> true;
            default -> false;
        };
    }

    private static AiRailDecision.RailResult<Receipt> observe(Receipt receipt) {
        String railOutcome = receipt.calls().stream().filter(call -> call.tool() == Tool.RAIL_PLAN)
                .reduce((previous, latest) -> latest).orElseThrow().outcome().name();
        return new AiRailDecision.RailResult<>(receipt, receipt.outcome().name(), railOutcome);
    }

    private static Result stopped(AuthorizedTurn scope, AiRailTurnBudget budget, Turn turn, String reason) {
        List<Call> calls = turn.calls();
        return new Result(scope.requestId(), budget.dispatchedCalls(calls.size()), null, null, Action.END, reason, calls,
                scope.targetTrip(), null);
    }
}
