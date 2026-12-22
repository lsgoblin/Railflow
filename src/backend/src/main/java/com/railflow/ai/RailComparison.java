package com.railflow.ai;

import com.railflow.rail.CityPlanner.Candidate;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.stream.Collectors;

final class RailComparison {
    private RailComparison() {}

    static String describe(List<Candidate> options, int selected, String reason) {
        Candidate choice = options.get(selected);
        var lines = new java.util.ArrayList<String>();
        lines.add((reason == null ? "按铁路默认顺序展示。" : reason) + " 时刻表含推算，非实时开行，未比较票价。");
        lines.add("当前 " + summary(choice));
        options.stream().filter(other -> !other.plan().equals(choice.plan())).limit(2).forEach(other -> {
            long minutes = arrival(other).until(arrival(choice), ChronoUnit.MINUTES);
            lines.add("备选 " + summary(other) + (minutes == 0 ? "，到达同一分钟" :
                    "，当前方案" + (minutes < 0 ? "早" : "晚") + Math.abs(minutes) + " 分钟到达"));
        });
        return String.join("\n", lines);
    }

    private static OffsetDateTime arrival(Candidate option) {
        var legs = option.plan().legs();
        var trains = legs.get(legs.size() - 1).trains();
        return OffsetDateTime.parse(trains.get(trains.size() - 1).arrivalDateTime());
    }

    private static String summary(Candidate option) {
        var legs = option.plan().legs();
        var names = legs.stream().flatMap(leg -> leg.trains().stream())
                .map(train -> train.trip().trainName()).collect(Collectors.joining(" → "));
        var m = option.metrics();
        return option.candidateId() + " " + names + "，换乘 " + (m.trains() - legs.size()) + " 次（跨站 "
                + m.crossCount() + " 次），交通 " + m.travelSeconds() / 60 + " 分钟，"
                + arrival(option).toLocalDateTime().toString().replace('T', ' ') + " 到达";
    }
}
