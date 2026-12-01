package com.railflow.ai;

import static com.railflow.ai.AiRailDecision.Action.*;
import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.railflow.ai.AiRailDecision.Decision;
import com.railflow.ai.AiRailDecision.RailResult;
import com.railflow.ai.AiRailDecision.Result;
import com.railflow.common.ApiException;
import com.railflow.common.ErrorCode;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class AiRailDecisionTest {
    private static final LocalDate FIRST = LocalDate.of(2026, 12, 1);
    private static final LocalDate NEXT = FIRST.plusDays(1);
    private static final LocalDate SERVICE_DAY = LocalDate.of(2026, 11, 16);
    private static final String DATASET = "gtfs-20261116-085531";
    private static final Instant NOW = Instant.parse("2026-12-01T02:00:00Z");

    @Test
    void firstCompleteReceiptPreviewsAndStopsAfterOneRailPlan() {
        var tools = new FixedHistory(SERVICE_DAY, false, budget(5));
        var result = run(tools, SERVICE_DAY);
        assertEquals(new Decision(PREVIEW, "goal_reached"), result.decision());
        assertEquals(0, result.planIndex());
        assertEquals(new Query(FIRST, SERVICE_DAY, DATASET, "VNP", "NKH"), result.authorizedRequest());
        var first = result.receipt();
        assertEquals(List.of(new Call("RAIL_PLAN", FIRST, SERVICE_DAY, "COMPLETE"),
                new Call("RAIL_GEOMETRY", null, SERVICE_DAY, "COMPLETE")), tools.calls);
        assertEquals(DATASET, first.datasetVersion());
        assertEquals("plan-fixture-1", first.planVersion());
        assertEquals("G531 VNP 06:08 → NKH 10:42", first.train());
        assertEquals(3, tools.budget.remainingCalls(tools.calls.size()));
        assertEquals(2, tools.budget.dispatchedCalls(tools.calls.size()));
    }

    @Test
    void onlyRailNoMatchAllowsTheAuthorizedNextDayWithTheSameHistoricalAnchor() {
        var tools = new FixedHistory(SERVICE_DAY, false, budget(5));
        var result = run(tools, SERVICE_DAY.minusDays(1));
        assertEquals(new Decision(PREVIEW, "goal_reached"), result.decision());
        assertEquals(1, result.planIndex());
        assertEquals(new Query(NEXT, SERVICE_DAY, DATASET, "VNP", "NKH"), result.authorizedRequest());
        var next = result.receipt();
        assertEquals(List.of(new Call("RAIL_PLAN", FIRST, SERVICE_DAY.minusDays(1), "NO_MATCH"),
                new Call("RAIL_PLAN", NEXT, SERVICE_DAY, "COMPLETE"),
                new Call("RAIL_GEOMETRY", null, SERVICE_DAY, "COMPLETE")), tools.calls);
        assertEquals(DATASET, next.datasetVersion());
        assertEquals(2, tools.budget.remainingCalls(tools.calls.size()));
        assertEquals(3, tools.budget.dispatchedCalls(tools.calls.size()));
    }

    @Test
    void firstTimeoutStopsAsServiceFaultEvenWithAnAuthorizedNextDay() {
        var tools = new FixedHistory(SERVICE_DAY, true, budget(5));
        var result = run(tools, SERVICE_DAY);
        assertEquals(new Decision(END, "service_timeout"), result.decision());
        assertEquals(0, result.planIndex());
        assertEquals(List.of(new Call("RAIL_PLAN", FIRST, SERVICE_DAY, "TIMEOUT")), tools.calls);
        assertEquals(1, tools.budget.dispatchedCalls(tools.calls.size()));
    }

    @Test
    void absentOrExhaustedAuthorizationAndNonRailNoMatchCannotContinue() {
        var tools = new FixedHistory(SERVICE_DAY, false, budget(5));
        var first = tools.plan(FIRST, SERVICE_DAY.minusDays(1));
        assertEquals(new Decision(ASK, "no_match"), decide(first, true, false, 0));
        assertEquals(new Decision(ASK, "no_match"), decide(first, false, true, 0));
        assertEquals(new Decision(END, "alternatives_exhausted"), decide(first, true, false, 1));
        assertEquals(new Decision(END, "invalid_receipt"),
                AiRailDecision.afterRailPlan("NO_MATCH", null, "QUERY", "QUERY_ONLY", true, true, 0));
        assertEquals(1, tools.calls.size());
    }

    @Test
    void authorizedQueriesEndOnceAllAlternativesAreExhausted() {
        var tools = new FixedHistory(SERVICE_DAY, false, budget(5));
        var result = run(tools, SERVICE_DAY.minusDays(2));
        assertEquals(new Decision(END, "alternatives_exhausted"), result.decision());
        assertEquals(List.of(new Call("RAIL_PLAN", FIRST, SERVICE_DAY.minusDays(2), "NO_MATCH"),
                new Call("RAIL_PLAN", NEXT, SERVICE_DAY.minusDays(1), "NO_MATCH")), tools.calls);
    }

    @Test
    void cancellationStopsAnOtherwiseAuthorizedNextQuery() {
        var cancelled = new AtomicBoolean();
        var budget = new AiRailTurnBudget(Clock.fixed(NOW, ZoneOffset.UTC), 5, NOW.plusSeconds(60), cancelled::get);
        var tools = new FixedHistory(SERVICE_DAY, false, budget);
        assertEquals("user_cancelled", assertThrows(AiRailTurnBudget.Stopped.class, () ->
                AiRailDecision.run("QUERY", "QUERY_ONLY", true, 2, index -> query(index, SERVICE_DAY.minusDays(1)), index -> {
                    var receipt = tools.plan(FIRST.plusDays(index), SERVICE_DAY.minusDays(1).plusDays(index));
                    cancelled.set(true);
                    return new RailResult<>(receipt, receipt.outcome(), railOutcome(receipt));
                }, budget::checkActive)).getMessage());
        assertEquals(List.of(new Call("RAIL_PLAN", FIRST, SERVICE_DAY.minusDays(1), "NO_MATCH")), tools.calls);
        assertEquals(4, budget.remainingCalls(tools.calls.size()));
    }

    @Test
    void cancelledCompleteResultDoesNotReachTheApplicationDecision() {
        var cancelled = new AtomicBoolean();
        var budget = new AiRailTurnBudget(Clock.fixed(NOW, ZoneOffset.UTC), 5, NOW.plusSeconds(60), cancelled::get);
        var tools = new FixedHistory(SERVICE_DAY, false, budget);
        assertEquals("user_cancelled", assertThrows(AiRailTurnBudget.Stopped.class, () ->
                AiRailDecision.run("MODIFY", "ITINERARY_CHANGE", false, 1, index -> query(index, SERVICE_DAY), index -> {
                    var receipt = tools.plan(FIRST, SERVICE_DAY);
                    cancelled.set(true);
                    return new RailResult<>(receipt, receipt.outcome(), railOutcome(receipt));
                }, budget::checkActive)).getMessage());
        assertEquals(List.of("RAIL_PLAN", "RAIL_GEOMETRY"), tools.calls.stream().map(Call::tool).toList());
    }

    @ParameterizedTest
    @CsvSource({"PARTIAL,partial_result", "UNCONNECTABLE,no_connection", "GEOMETRY_MISSING,geometry_missing",
            "DATE_OUTSIDE_COVERAGE,date_outside_coverage"})
    void incompleteRailResultsExplainTheirOwnOutcome(String outcome, String reason) {
        assertEquals(new Decision(EXPLAIN, reason),
                AiRailDecision.afterRailPlan(outcome, "COMPLETE", "MODIFY", "ITINERARY_CHANGE", true, true, 0));
    }

    @Test
    void completeReceiptOffersApplicationOnlyForAnAuthorizedChange() {
        assertEquals(new Decision(APPLY, "goal_reached"),
                AiRailDecision.afterRailPlan("COMPLETE", "COMPLETE", "MODIFY", "ITINERARY_CHANGE", false, false, 0));
        assertEquals(new Decision(END, "invalid_receipt"),
                AiRailDecision.afterRailPlan("COMPLETE", "COMPLETE", "QUERY", "ITINERARY_CHANGE", false, false, 0));
    }

    @Test
    void modelAdviceCanRequestClarificationAndCannotExpandTheConfirmedScope() {
        var explain = new Decision(EXPLAIN, "partial_result");
        assertEquals(new Decision(ASK, "partial_result"), AiRailDecision.withAdvice(explain, "ASK"));
        assertEquals(explain, AiRailDecision.withAdvice(explain, "CONTINUE"));
        var preview = new Decision(PREVIEW, "goal_reached");
        assertEquals(preview, AiRailDecision.withAdvice(preview, "APPLY"));
        var timeout = new Decision(END, "service_timeout");
        assertEquals(timeout, AiRailDecision.withAdvice(timeout, "CONTINUE"));
    }

    @Test
    void readsOnlyStructuredModelAdvice() throws Exception {
        var mapper = new ObjectMapper();
        assertEquals("ASK", AiRailAdvice.action(mapper.readTree("{\"action\":\"ASK\"}")));
        assertEquals("EXPLAIN", AiRailAdvice.action(mapper.readTree("{\"action\":\"EXPLAIN\"}")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"action\":\"APPLY\"}", "{\"action\":\"CONTINUE\"}", "{\"action\":42}",
            "{\"action\":\"ASK\",\"departureDate\":\"2026-12-02\"}", "{\"action\":\"EXPLAIN\",\"train\":\"G1\"}"})
    void rejectsAdviceThatTriesToChooseToolActionsOrProvideBusinessFacts(String json) throws Exception {
        var result = new ObjectMapper().readTree(json);
        assertEquals(ErrorCode.AI_INVALID_RESPONSE, assertThrows(ApiException.class, () -> AiRailAdvice.action(result)).code());
    }

    @Test
    void actualDispatchesSpendTheBudgetWhileDeadlineAndCancellationHaveDistinctReasons() {
        var tools = new FixedHistory(SERVICE_DAY, false, budget(1));
        assertEquals("call_budget", assertThrows(AiRailTurnBudget.Stopped.class,
                () -> tools.plan(FIRST, SERVICE_DAY)).getMessage());
        assertEquals(List.of(new Call("RAIL_PLAN", FIRST, SERVICE_DAY, "COMPLETE")), tools.calls);
        assertEquals(0, tools.budget.remainingCalls(tools.calls.size()));
        assertEquals(1, tools.budget.dispatchedCalls(tools.calls.size()));

        var clock = Clock.fixed(NOW, ZoneOffset.UTC);
        var deadline = new AiRailTurnBudget(clock, 2, NOW, () -> false);
        assertEquals("time_budget", assertThrows(AiRailTurnBudget.Stopped.class, () -> deadline.assertCanDispatch(0)).getMessage());
        assertEquals(2, deadline.remainingCalls(0));
        assertEquals(0, deadline.dispatchedCalls(0));

        var cancelled = new AtomicBoolean();
        var bounded = new AiRailTurnBudget(clock, 20, NOW.plusSeconds(120), cancelled::get);
        assertEquals(6, bounded.remainingCalls(0));
        assertEquals(NOW.plusSeconds(75), bounded.deadline());
        bounded.beforeModelDispatch(0);
        assertEquals(1, bounded.dispatchedCalls(0));
        cancelled.set(true);
        assertEquals("user_cancelled", assertThrows(AiRailTurnBudget.Stopped.class, bounded::checkActive).getMessage());
    }

    @Test
    void cancellationBetweenCapacityCheckAndDispatchDoesNotSpendCalls() {
        var cancelled = new AtomicBoolean();
        var budget = new AiRailTurnBudget(Clock.fixed(NOW, ZoneOffset.UTC), 5, NOW.plusSeconds(60), cancelled::get);
        budget.assertCanDispatch(0);
        cancelled.set(true);
        assertEquals("user_cancelled", assertThrows(AiRailTurnBudget.Stopped.class, budget::checkActive).getMessage());
        assertEquals(0, budget.dispatchedCalls(0));
    }

    private static Decision decide(FixtureReceipt receipt, boolean continueOnNoMatch, boolean nextAuthorized, int index) {
        return AiRailDecision.afterRailPlan(receipt.outcome(), railOutcome(receipt), "QUERY", "QUERY_ONLY",
                continueOnNoMatch, nextAuthorized, index);
    }

    private static Result<Query, FixtureReceipt> run(FixedHistory tools, LocalDate firstReference) {
        return AiRailDecision.run("QUERY", "QUERY_ONLY", true, 2, index -> query(index, firstReference), index -> {
            Query request = query(index, firstReference);
            FixtureReceipt receipt = tools.plan(request.departureDate(), request.referenceDate());
            return new RailResult<>(receipt, receipt.outcome(), railOutcome(receipt));
        }, tools.budget::checkActive);
    }

    private static Query query(int index, LocalDate firstReference) {
        return new Query(FIRST.plusDays(index), firstReference.plusDays(index), DATASET, "VNP", "NKH");
    }

    private static String railOutcome(FixtureReceipt receipt) {
        return receipt.calls().stream().filter(call -> call.tool().equals("RAIL_PLAN"))
                .reduce((earlier, later) -> later).orElseThrow().outcome();
    }

    private static AiRailTurnBudget budget(int remaining) {
        return new AiRailTurnBudget(Clock.fixed(NOW, ZoneOffset.UTC), remaining, NOW.plusSeconds(60), () -> false);
    }

    private record Call(String tool, LocalDate departureDate, LocalDate referenceDate, String outcome) {}

    private record Query(LocalDate departureDate, LocalDate referenceDate, String datasetVersion, String origin,
                         String destination) {}

    private record FixtureReceipt(String datasetVersion, String planVersion, String outcome, String train,
                                  List<Call> calls) {}

    // Fixed G531 historical service and controlled tool availability, independent of the live database/provider.
    private static final class FixedHistory {
        private final LocalDate serviceDay;
        private final boolean timeout;
        private final AiRailTurnBudget budget;
        private final List<Call> calls = new ArrayList<>();

        private FixedHistory(LocalDate serviceDay, boolean timeout, AiRailTurnBudget budget) {
            this.serviceDay = serviceDay;
            this.timeout = timeout;
            this.budget = budget;
        }

        FixtureReceipt plan(LocalDate departure, LocalDate reference) {
            budget.assertCanDispatch(calls.size());
            String outcome = timeout ? "TIMEOUT" : serviceDay.equals(reference) ? "COMPLETE" : "NO_MATCH";
            calls.add(new Call("RAIL_PLAN", departure, reference, outcome));
            if (!outcome.equals("COMPLETE")) return new FixtureReceipt(DATASET, null, outcome, null, List.copyOf(calls));
            budget.assertCanDispatch(calls.size());
            calls.add(new Call("RAIL_GEOMETRY", null, reference, "COMPLETE"));
            return new FixtureReceipt(DATASET, "plan-fixture-1", outcome, "G531 VNP 06:08 → NKH 10:42", List.copyOf(calls));
        }
    }
}
