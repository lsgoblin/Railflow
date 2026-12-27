package com.railflow.rail;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.*;
import com.railflow.common.ApiException;
import com.railflow.common.ErrorCode;
import java.time.*;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

/** Recheck a stored projection, never accept a station pair or a train from the browser. */
@Service
@Profile("web")
public class AgentInventory {
    private final LiveDirect direct;
    private final AgentRailService railway;
    AgentInventory(LiveDirect direct, AgentRailService railway) { this.direct=direct; this.railway=railway; }

    record Pair(LocalDate date,String from,String to) {}
    record Segment(Pair pair,String number,String code,Instant departure,Instant arrival) {
        static Segment of(LiveDirect.Train t) {
            return new Segment(new Pair(t.departureAt().atZoneSameInstant(LiveRail.ZONE).toLocalDate(),t.fromCode(),t.toCode()),
                    t.trainNo(),t.trainCode(),t.departureAt().toInstant(),t.arrivalAt().toInstant());
        }
        static Segment of(JsonNode t) {
            var start=OffsetDateTime.parse(t.path("departureAt").asText());
            var date=start.atZoneSameInstant(LiveRail.ZONE).toLocalDate();
            return new Segment(new Pair(date,t.path("fromCode").asText(),t.path("toCode").asText()),
                    t.path("trainNo").asText(),t.path("trainCode").asText(),start.toInstant(),
                    OffsetDateTime.parse(t.path("arrivalAt").asText()).toInstant());
        }
        boolean matches(LiveDirect.Train t) {
            return equals(of(t));
        }
    }
    record Stock(List<LiveDirect.Train> trains,String failure) {}

    private Stock lookup(Pair pair) {
        try {
            var reply=direct.query("tickets",pair.date,pair.from,pair.to);
            List<LiveDirect.Train> trains=new ArrayList<>();
            for (var row:reply.rows("trains")) {
                var t=LiveDirect.parse(pair.date,row,reply.stamp(),null,null,null);
                if (t!=null) trains.add(t);
            }
            return new Stock(trains,null);
        } catch (LiveRail.Failure ex) {
            return new Stock(List.of(),switch (ex.getMessage()) {
                case "QUOTA", "RATE_LIMIT", "TIMEOUT" -> ex.getMessage();
                case "MISMATCH" -> "RECHECK";
                default -> "FAILED";
            });
        }
    }

    public static boolean fresh(JsonNode train,OffsetDateTime now) {
        var stamp=OffsetDateTime.parse(train.at("/tickets/queriedAt").asText());
        return !train.has("inventoryError") && !stamp.isAfter(now) && stamp.plusSeconds(30).isAfter(now)
                && stamp.atZoneSameInstant(LiveRail.ZONE).toLocalDate().equals(now.atZoneSameInstant(LiveRail.ZONE).toLocalDate());
    }

    public static void expose(ObjectNode result, OffsetDateTime now) {
        if (result.path("candidates").isEmpty()) return;
        result.put("serverTime",now.toString());
        for (var candidate:result.path("candidates")) {
            var plan=(ObjectNode)candidate.get("plan");
            var flat=plan.putArray("trains");
            for (var leg:plan.path("legs")) for (var train:leg.path("trains")) {
                var t=(ObjectNode)train;
                if (!fresh(t,now)) {
                    t.remove("canWebBuy");
                    t.put("inventoryState",t.has("inventoryError") ? "FAILED" : "EXPIRED");
                    for (var seat:t.path("seats")) ((ObjectNode)seat).remove(List.of("availability","count"));
                } else t.put("inventoryState","CURRENT");
                flat.add(t);
            }
        }
    }

    public void refresh(ObjectNode result,Integer option,Integer segment,Runnable check,OffsetDateTime now) {
        var candidates=result.path("candidates");
        if (candidates.isEmpty() || option==null && segment!=null || option!=null && !candidates.has(option))
            throw new ApiException(ErrorCode.VALIDATION_FAILED);
        String version=result.path("datasetVersion").asText();
        railway.verifyVersion(version);
        var targets=new HashSet<Segment>();
        var all=new ArrayList<ObjectNode>();
        for (int i=0;i<candidates.size();i++) {
            var plan=candidates.get(i).path("plan");
            int index=0;
            for (var leg:plan.path("legs")) for (var train:leg.path("trains")) {
                var t=(ObjectNode)train;
                all.add(t);
                if ((option==null || option==i) && (segment==null || segment==index) && !fresh(t,now)) targets.add(Segment.of(t));
                index++;
            }
            if (segment!=null && i==option && (segment<0 || segment>=index)) throw new ApiException(ErrorCode.VALIDATION_FAILED);
        }
        var cache=new HashMap<Pair,Stock>();
        for (var t:all) {
            var key=Segment.of(t);
            if (!targets.contains(key) || fresh(t,now)) continue;
            check.run();
            var stock=cache.computeIfAbsent(key.pair,p -> LiveRail.guarded(check,()->lookup(p)));
            var exact=stock.trains.stream().filter(key::matches).filter(row->row.from().equals(t.path("from").asText())
                    && row.to().equals(t.path("to").asText())).toList();
            if (exact.size()!=1) {
                t.put("inventoryError",Objects.requireNonNullElse(stock.failure,"RECHECK"));
                continue;
            }
            var live=exact.get(0);
            if (!t.has("scheduleAt")) t.put("scheduleAt",t.at("/tickets/queriedAt").asText());
            t.putObject("tickets").put("source",live.tickets().source()).put("queriedAt",live.tickets().queriedAt().toString());
            t.remove(List.of("inventoryError","canWebBuy"));
            var updates=new LinkedHashMap<String,LiveDirect.Seat>();
            for (var seat:live.seats()) updates.put(seat.seatType(),seat);
            var seats=t.withArray("seats");
            for (var s:seats) {
                var seat=(ObjectNode)s;
                var update=updates.remove(s.path("seatType").asText());
                seat.remove("count");
                seat.put("availability",update==null ? "UNKNOWN" : update.availability());
                if (update!=null && update.count()!=null) seat.put("count",update.count());
            }
            for (var seat:updates.values()) seats.addObject().put("seatType",seat.seatType()).put("availability",seat.availability())
                    .put("count",seat.count()).putNull("publishedPrice");
        }
        check.run();
        railway.verifyVersion(version);
    }
}
