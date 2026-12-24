package com.railflow.rail;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.*;
import java.time.format.DateTimeParseException;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;

@RestController
@Profile("web")
class LiveBoard {
    private final LiveDirect direct;
    LiveBoard(LiveDirect direct) { this.direct = direct; }

    record Entry(String trainCode, String origin, String destination, OffsetDateTime departureAt,
                 String gate, String status) {}
    record Board(String station, String code, LiveRail.Stamp source, List<Entry> entries,
                 int omitted, String error) {}

    @GetMapping("/api/live/board")
    Board board(@RequestParam("station") String code) {
        var directory = direct.catalog.load(direct.datasets.resolveActive().row());
        var local = directory.stations().get(code);
        LiveDirect.check(local!=null);
        String name = local.station().stopName();
        try {
            direct.end(directory,new LiveDirect.Node(local.cityId(),null,code,null),true);
            var reply = direct.api.get("station-info",Map.of("station",code));
            return parse(reply,name,code);
        } catch (LiveRail.Failure e) {
            return new Board(name,code,null,List.of(),0,e.getMessage());
        }
    }

    static Board parse(LiveRail.Reply reply,String name,String code) {
        if (!name.equals(reply.data().path("station").asText())) throw new LiveRail.Failure("MISMATCH");
        var rows = reply.rows("detail");
        var entries = new ArrayList<Entry>();
        for (JsonNode row : rows) {
            if (!row.isArray() || row.size()!=6 || row.path(0).asText("").isBlank()) continue;
            try {
                var time = LocalDateTime.parse(row.path(3).asText("").replace(' ','T'))
                        .atZone(LiveRail.ZONE).toOffsetDateTime();
                entries.add(new Entry(row.get(0).asText(),row.get(1).asText(""),row.get(2).asText(""),
                        time,row.get(4).asText(""),row.get(5).asText("")));
            } catch (DateTimeParseException ignored) {
                // Do not assign a calendar day to an unverified clock reading.
            }
        }
        if (!rows.isEmpty() && entries.isEmpty()) throw new LiveRail.Failure("FORMAT");
        entries.sort(Comparator.comparing(Entry::departureAt));
        return new Board(name,code,reply.stamp(),entries,rows.size()-entries.size(),null);
    }
}
