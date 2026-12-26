package com.railflow.rail;

import com.fasterxml.jackson.databind.JsonNode;
import com.railflow.common.ApiException;
import com.railflow.common.ErrorCode;
import com.railflow.common.Params;
import java.time.OffsetDateTime;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

/** Read-only projections of the manual planner. No HttpSession, adoption or save capability. */
@Service
@Profile("web")
public class AgentRailService {
    private final DatasetResolver datasets;
    private final CityCatalog catalog;
    private final LivePlanner planner;

    AgentRailService(DatasetResolver datasets, CityCatalog catalog, LivePlanner planner) {
        this.datasets = datasets;
        this.catalog = catalog;
        this.planner = planner;
    }

    public Object execute(String name, JsonNode args, Runnable active, String expectedVersion) {
        active.run();
        var dataset = datasets.resolveActive();
        String version = dataset.row().versionName;
        if (expectedVersion != null && !expectedVersion.equals(version)) throw new ApiException(ErrorCode.DATASET_NOT_ACTIVE);
        Object result = switch (name) {
            case "search_city", "search_station" -> directory(catalog.load(dataset.row()), version, name.equals("search_city"), args);
            case "search_trains" -> LiveRail.guarded(active, () -> search(request(args), dataset));
            default -> throw new ApiException(ErrorCode.AI_TOOL_NOT_ALLOWED);
        };
        active.run();
        verifyVersion(version);
        return result;
    }

    public void verifyVersion(String version) {
        if (!version.equals(datasets.resolveActive().row().versionName)) throw new ApiException(ErrorCode.DATASET_NOT_ACTIVE);
    }

    record Match(String cityId, String name, String administration, String stopId, String stopName, String stationGroupId) {
        static Match from(CityCatalog.Location location) {
            var city = location.city();
            var station = location.station();
            return new Match(city.cityId(), city.name(), city.administration(),
                    station == null ? null : station.station().stopId(), station == null ? null : station.station().stopName(),
                    station == null ? null : station.stationGroupId());
        }
    }

    record Matches(String query, String status, boolean truncated, List<Match> matches) {}
    static Object directory(CityCatalog.Snapshot catalog, String version, boolean cities, JsonNode args) {
        if (cities) fields(args, "queries"); else fields(args, "queries", "cityId");
        String city = optional(args, "cityId", 64);
        if (city != null) catalog.requireCity(city);
        var queries = args.path("queries");
        LiveDirect.check(queries.isArray() && !queries.isEmpty() && queries.size() <= 6);
        var results = new ArrayList<Matches>();
        for (var term : queries) {
            var query = Params.requireText(Params.trimUnicodeWhitespace(term.textValue()), "query", 64);
            var entries = catalog.search(query).stream().filter(l -> (l.station() == null) == cities)
                    .filter(l -> city == null || city.equals(l.city().cityId())).toList();
            String status = entries.isEmpty() ? "NO_MATCH" : entries.size() == 1 ? "UNIQUE_MATCH" : "AMBIGUOUS";
            results.add(new Matches(query, status, entries.size() > 12, entries.stream().limit(12).map(Match::from).toList()));
        }
        return Map.of("status", "OK", "datasetVersion", version, "results", results);
    }

    private static void fields(JsonNode node, String... names) {
        LiveDirect.check(node.isObject());
        var allowed = Set.of(names);
        node.fieldNames().forEachRemaining(field -> LiveDirect.check(allowed.contains(field)));
    }

    private static Integer positive(JsonNode node, String name) {
        if (!node.has(name)) return null;
        var value = node.get(name);
        LiveDirect.check(value.isIntegralNumber() && value.canConvertToInt() && value.intValue() > 0);
        return value.intValue();
    }

    private static String optional(JsonNode node, String key, int max) {
        return node.has(key) ? Params.requireText(node.get(key).textValue(), key, max) : null;
    }

    static LiveDirect.Request request(JsonNode args) {
        fields(args, "travelDate", "nodes", "seatType", "availableOnly", "minimumTransferMinutes", "earliest", "latest");
        LiveDirect.check(!args.has("availableOnly") || args.get("availableOnly").isBoolean());
        var nodes = args.path("nodes");
        LiveDirect.check(nodes.isArray() && nodes.size() >= 2 && nodes.size() <= 6);
        var route = new ArrayList<LiveDirect.Node>();
        for (var node : nodes) {
            fields(node, "cityId", "arrivalStopId", "departureStopId", "stayDays");
            if (route.isEmpty()) LiveDirect.check(!node.has("arrivalStopId") && !node.has("stayDays"));
            if (route.size() == nodes.size()-1) LiveDirect.check(!node.has("departureStopId") && !node.has("stayDays"));
            route.add(new LiveDirect.Node(Params.requireText(node.path("cityId").textValue(), "cityId", 64),
                    optional(node, "arrivalStopId", 64), optional(node, "departureStopId", 64), positive(node, "stayDays")));
        }
        return new LiveDirect.Request(Params.requireIsoDate(args.path("travelDate").textValue(), "travelDate").toString(),
                route, optional(args, "seatType", 16), args.path("availableOnly").booleanValue(),
                positive(args, "minimumTransferMinutes"), optional(args, "earliest", 5), optional(args, "latest", 5));
    }

    record Fare(String seatType, String knownSubtotal, String total, int missingPrices) {}
    record Candidate(UUID id, LivePlanner.Plan plan, List<Fare> fares) {}
    record Result(String status, List<Candidate> candidates, OffsetDateTime serverTime, String datasetVersion) {}

    private Result search(LiveDirect.Request request, DatasetResolver.Resolved dataset) {
        var plans = planner.choices(request, true, dataset);
        var items = plans.stream().limit(4).map(p -> candidate(p, request.seatType())).toList();
        return new Result(plans.get(0).status(), items, OffsetDateTime.now(LiveRail.ZONE), dataset.row().versionName);
    }

    static Candidate candidate(LivePlanner.Plan plan, String seat) {
        var path = new LivePlanner.Path(plan.legs(), plan.status(), plan.nextDate(), plan.reason());
        var types = seat == null ? plan.trains().stream().flatMap(t -> t.seats().stream())
                .map(LiveDirect.Seat::seatType).distinct().toList() : List.of(seat);
        var fares = types.stream().map(type -> {
            var priced = LivePlanner.summarize(path, type, Set.of(), Set.of());
            return new Fare(type, priced.knownSubtotal(), priced.total(), priced.missingPrices());
        }).toList();
        return new Candidate(path.complete() ? UUID.randomUUID() : null, plan, fares);
    }
}
