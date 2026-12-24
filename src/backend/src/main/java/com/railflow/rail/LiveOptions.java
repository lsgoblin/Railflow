package com.railflow.rail;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.servlet.http.HttpSession;
import java.time.*;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;
import static com.railflow.rail.LivePlanner.*;

@RestController
@Profile("web")
public class LiveOptions {
    private static final String KEY = LiveOptions.class.getName();
    private final LivePlanner planner;
    private final DatasetResolver datasets;
    private final ObjectMapper json;

    LiveOptions(LivePlanner planner, DatasetResolver datasets, ObjectMapper json) {
        this.planner = planner;
        this.datasets = datasets;
        this.json = json;
    }

    public record Item(UUID id, Plan plan) {}
    public record Batch(List<Item> candidates, OffsetDateTime serverTime, String datasetVersion) {
        public String status() { return candidates.get(0).plan.status(); }
    }
    record Choice(Instant expires, ObjectNode snapshot) {}
    static final class Selections {
        final Map<UUID,Choice> entries = new LinkedHashMap<>();
        synchronized UUID add(ObjectNode snapshot, Instant now) {
            entries.values().removeIf(c -> !now.isBefore(c.expires));
            if (entries.size()>=512) entries.remove(entries.keySet().iterator().next());
            var id = UUID.randomUUID();
            entries.put(id,new Choice(now.plusSeconds(1800),snapshot));
            return id;
        }
        synchronized ObjectNode get(UUID id, Instant now) {
            var choice = entries.get(id);
            return choice==null || !now.isBefore(choice.expires) ? null : choice.snapshot.deepCopy();
        }
    }

    public static ObjectNode selected(HttpSession session, UUID id) {
        if (session==null || !(session.getAttribute(KEY) instanceof Selections selections)) return null;
        return selections.get(id,Instant.now());
    }

    String currentVersion() { return datasets.resolveActive().row().versionName; }

    @PostMapping("/api/live/options")
    Batch options(@RequestBody LiveDirect.Request input, @RequestParam(name="rank",defaultValue="") String rank, HttpSession session) {
        var version = datasets.resolveActive().row().versionName;
        var plans = planner.choices(input,true);
        LiveDirect.check(version.equals(datasets.resolveActive().row().versionName));
        sort(plans,rank);
        Selections selections;
        synchronized (org.springframework.web.util.WebUtils.getSessionMutex(session)) {
            if (session.getAttribute(KEY)==null) session.setAttribute(KEY,new Selections());
            selections = (Selections)session.getAttribute(KEY);
        }
        var items = plans.stream().map(plan -> new Item("MATCHED".equals(plan.status())
                ? selections.add(snapshot(input,plan,version),Instant.now()) : null,plan)).toList();
        return new Batch(items,OffsetDateTime.now(LiveRail.ZONE),version);
    }

    static void sort(List<Plan> plans, String rank) {
        Comparator<Plan> order = switch (rank) {
            case "TIME" -> Comparator.comparingLong(p -> p.legs().stream().mapToLong(l ->
                    Duration.between(l.trains().get(0).departureAt(),
                            l.trains().get(l.trains().size()-1).arrivalAt()).getSeconds()).sum());
            case "WAIT" -> Comparator.comparingLong(p -> p.legs().stream().flatMap(l -> l.connections().stream())
                    .mapToLong(Connection::waitSeconds).sum());
            case "GDC" -> Comparator.comparingDouble(p -> -p.trains().stream()
                    .filter(t -> t.trainCode().matches("[GDC].*")).count()/(double)Math.max(1,p.trains().size()));
            default -> Comparator.comparingInt(Plan::transfers);
        };
        plans.sort(order.thenComparingInt(Plan::transfers));
    }

    ObjectNode snapshot(LiveDirect.Request input, Plan plan, String version) {
        var snapshot = json.createObjectNode();
        var conditions = snapshot.putObject("conditions");
        conditions.put("datasetVersion",version).put("departureDate",input.travelDate())
                .put("minimumTransferMinutes",input.minimumTransferMinutes()==null ? 30 : input.minimumTransferMinutes())
                .put("seatType",input.seatType()).put("availableOnly",input.availableOnly());
        conditions.set("nodes",json.valueToTree(input.nodes()));
        if (input.earliest()!=null || input.latest()!=null)
            conditions.putObject("firstDepartureWindow").put("earliest",input.earliest()).put("latest",input.latest());
        var refs = snapshot.putArray("liveSegments");
        for (var leg : plan.legs()) for (var train : leg.trains()) {
            refs.addObject().put("leg",leg.index()).put("trainCode",train.trainCode()).put("trainNo",train.trainNo())
                    .put("fromCode",train.fromCode()).put("toCode",train.toCode())
                    .put("from",train.from()).put("to",train.to())
                    .put("departureAt",train.departureAt().toString()).put("arrivalAt",train.arrivalAt().toString());
        }
        return snapshot;
    }
}
