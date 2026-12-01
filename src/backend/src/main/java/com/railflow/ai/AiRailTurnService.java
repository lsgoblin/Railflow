package com.railflow.ai;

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
                          Request primary, ContinueWhen continueWhen, List<Alternative> alternatives) {}

    record Result(String requestId, int dispatchedCalls, Request request, Receipt receipt,
                  Action action, String reason, List<Call> calls) {}

    @FunctionalInterface
    interface Advisor {
        String action(Receipt receipt, Instant deadline, Runnable beforeDispatch, Runnable checkActive);
    }

    Result execute(AuthorizedTurn scope, LongSupplier currentVersion, AiRailTurnBudget budget, Advisor advisor) {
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

        try {
            turn.authorizeRail(scope.primary(), scope.continueWhen(), scope.alternatives());
            var result = AiRailDecision.run(scope.operation().name(), scope.boundary().name(),
                    scope.continueWhen() == ContinueWhen.NO_MATCH, turn.authorizedRailQueryCount(),
                    turn::railRequestForDispatch, index -> observe(turn.plan(index)), checkCurrent);
            var decision = result.decision();
            if (decision.action() == Action.EXPLAIN && advisor != null && budget.remainingCalls(turn.calls().size()) > 0) {
                try {
                    String advice = advisor.action(result.receipt(), budget.deadline(), () -> {
                        checkCurrent.run();
                        budget.beforeModelDispatch(turn.calls().size());
                    }, checkCurrent);
                    decision = AiRailDecision.withAdvice(decision, advice);
                } catch (ApiException ex) {
                    decision = switch (ex.code()) {
                        // Optional advice failures leave the verified railway decision intact.
                        case AI_TIMEOUT, AI_UNAVAILABLE, AI_NOT_CONFIGURED, AI_BUSY, AI_INVALID_RESPONSE -> decision;
                        default -> throw ex;
                    };
                }
                checkCurrent.run();
            }
            List<Call> calls = turn.calls();
            return new Result(scope.requestId(), budget.dispatchedCalls(calls.size()), result.authorizedRequest(),
                    result.receipt(), decision.action(), decision.reason(), calls);
        } catch (AiRailTurnBudget.Stopped stopped) {
            return stopped(scope, budget, turn, stopped.getMessage());
        } catch (ApiException ex) {
            if (ex.code() != ErrorCode.AI_ITINERARY_VERSION_MISMATCH) throw ex;
            return stopped(scope, budget, turn, "route_changed");
        }
    }

    private static AiRailDecision.RailResult<Receipt> observe(Receipt receipt) {
        String railOutcome = receipt.calls().stream().filter(call -> call.tool() == Tool.RAIL_PLAN)
                .reduce((previous, latest) -> latest).orElseThrow().outcome().name();
        return new AiRailDecision.RailResult<>(receipt, receipt.outcome().name(), railOutcome);
    }

    private static Result stopped(AuthorizedTurn scope, AiRailTurnBudget budget, Turn turn, String reason) {
        List<Call> calls = turn.calls();
        return new Result(scope.requestId(), budget.dispatchedCalls(calls.size()), null, null, Action.END, reason, calls);
    }
}
