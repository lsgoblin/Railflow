package com.railflow.ai;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.function.BooleanSupplier;

/** Tracks the budget of a single server turn, including work nested within one API request. */
final class AiRailTurnBudget {
    private static final int MAX_CALLS = 6;
    static final int MAX_DURATION_SECONDS = 75;
    private static final Duration MAX_DURATION = Duration.ofSeconds(MAX_DURATION_SECONDS);

    private final Clock clock;
    private final Instant deadline;
    private final BooleanSupplier cancelled;
    private final int callLimit;
    private int modelCalls;

    AiRailTurnBudget(Clock clock, int remainingCalls, Instant deadline, BooleanSupplier cancelled) {
        if (remainingCalls < 0) throw new IllegalArgumentException("remainingCalls must be non-negative");
        this.clock = clock;
        this.callLimit = Math.min(remainingCalls, MAX_CALLS);
        Instant maximumDeadline = clock.instant().plus(MAX_DURATION);
        this.deadline = deadline.isBefore(maximumDeadline) ? deadline : maximumDeadline;
        this.cancelled = cancelled;
    }

    void checkActive() {
        if (cancelled.getAsBoolean()) throw new Stopped("user_cancelled");
        if (!clock.instant().isBefore(deadline)) throw new Stopped("time_budget");
    }

    void assertCanDispatch(int toolCalls) {
        checkActive();
        if (remainingCalls(toolCalls) <= 0) throw new Stopped("call_budget");
    }

    void beforeModelDispatch(int toolCalls) {
        assertCanDispatch(toolCalls);
        modelCalls++;
    }

    int remainingCalls(int toolCalls) {
        return callLimit - dispatchedCalls(toolCalls);
    }

    int dispatchedCalls(int toolCalls) {
        return modelCalls + toolCalls;
    }

    Instant deadline() {
        return deadline;
    }

    static final class Stopped extends RuntimeException {
        Stopped(String reason) {
            super(reason);
        }
    }
}
