package com.railflow.rail;

import com.railflow.rail.CityPlanner.*;
import com.railflow.rail.dto.MvpDtos;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RailRankingTest {
    private Train train(String name, String start, String end) {
        var trip = new MvpDtos.TripSummary(null, name, name, null, null, 1, 2, null, null, null);
        return new Train(null, null, null, trip, start + ":00+08:00", end + ":00+08:00", null, null);
    }

    private Candidate option(String id, Leg... legs) {
        return new Candidate(id, new Plan("v", null, null, 0, List.of(), List.of(legs), null, null));
    }

    @Test
    void stableRankingAndExactBreakdown() {
        var direct = option("slow", new Leg(0, "A", "B", 0,
                List.of(train("K1", "2026-12-20T20:00", "2026-12-21T08:00")), List.of()));
        var fastLeg = new Leg(0, "A", "B", 1, List.of(
                train("G2", "2026-12-20T22:00", "2026-12-20T23:40"),
                train("D3", "2026-12-21T00:20", "2026-12-21T01:00")),
                List.of(new Connection("X", "Y", true, 600, 1800, 2400, "test")));
        var fast = option("fast", fastLeg);
        var later = option("later", new Leg(0, "A", "B", 0,
                List.of(train(null, "2026-12-20T21:00", "2026-12-21T09:00")), List.of()));
        var plans = new ComparablePlans(direct.plan(), List.of(direct, later, fast));
        assertEquals(new Metrics(8400, 2400, 0, 10800, 1, 2, 2), fast.metrics());
        assertSame(fast.plan(), CityPlanner.ranked(plans, "TIME").plan());
        assertEquals(List.of(fast, direct, later), CityPlanner.ranked(plans, "GDC").candidates());
        assertEquals(plans, CityPlanner.ranked(plans, "WAIT"));
        assertSame(plans, CityPlanner.ranked(plans, ""));
        var stay = option("stay", fastLeg, new Leg(1, "B", "C", 0,
                List.of(train("C1", "2026-12-22T02:00", "2026-12-22T03:00")), List.of()));
        assertEquals(new Metrics(12000, 2400, 90000, 14400, 1, 3, 3), stay.metrics());
    }
}
