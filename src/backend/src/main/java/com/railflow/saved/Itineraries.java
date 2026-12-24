package com.railflow.saved;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.railflow.common.ApiException;
import com.railflow.common.ErrorCode;
import com.railflow.rail.CityCatalog;
import com.railflow.rail.CityPlanner;
import com.railflow.rail.DatasetResolver;
import com.railflow.rail.GeometryService;
import com.railflow.rail.dto.MvpDtos;
import com.railflow.saved.mapper.ItineraryMapper;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Profile("web")
public class Itineraries {
    public enum Operation { SAVE, RENAME, DELETE }

    public record Selection(CityPlanner.Request conditions, CityPlanner.Plan plan, String preference,
                            String suggestedRegion, String explanation, String intent,
                            @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
                            UUID liveSelection) {}
    public record Command(UUID clientRequestId, Operation operation, UUID id, Long baseVersion,
                          String name, Selection selection) {}
    public record Result(String id, long version, String updatedAt, boolean deleted) {}
    public record Detail(ItineraryMapper.Summary item, JsonNode snapshot, boolean needsRecalculation) {}
    public record Page(List<ItineraryMapper.Summary> items, boolean hasMore) {}

    private final ItineraryMapper store;
    private final ObjectMapper json;
    private final CityPlanner planner;
    private final CityCatalog cities;
    private final DatasetResolver datasets;
    private final GeometryService geometry;

    public Itineraries(ItineraryMapper store, ObjectMapper json, CityPlanner planner, CityCatalog cities,
                       DatasetResolver datasets, GeometryService geometry) {
        this.store = store;
        this.json = json;
        this.planner = planner;
        this.cities = cities;
        this.datasets = datasets;
        this.geometry = geometry;
    }

    public Page list(long owner, java.time.LocalDateTime before, UUID cursor) {
        if ((before == null) != (cursor == null)) throw invalid();
        var rows = store.page(owner, before, cursor == null ? null : cursor.toString());
        return new Page(rows.stream().limit(20).toList(), rows.size() > 20);
    }

    public Detail open(long owner, UUID id) {
        var row = store.open(owner, id.toString());
        if (row == null) throw new ApiException(ErrorCode.NOT_FOUND);
        var snapshot = read(row.snapshot(), JsonNode.class);
        boolean stale;
        try {
            var active = datasets.resolveActive().row();
            var source = snapshot.path("dataset");
            stale = !source.path("version").asText().equals(active.versionName)
                    || !source.path("sha256").asText().equals(active.sha256);
        } catch (ApiException e) {
            if (e.code() != ErrorCode.DATASET_NOT_READY) throw e;
            stale = true;
        }
        var summary = new ItineraryMapper.Summary(row.id(), row.version(), row.name(), row.route(),
                row.departureDate(), row.updatedAt());
        return new Detail(summary, snapshot, stale);
    }

    public Result receipt(long owner, UUID requestId) {
        var row = store.lookup(owner, requestId.toString());
        if (row == null) throw new ApiException(ErrorCode.NOT_FOUND);
        return read(row.receipt(), Result.class);
    }

    // Reserving the unique owner/request pair serializes retries, including concurrent first saves.
    @Transactional
    public Result write(long owner, Command command, jakarta.servlet.http.HttpSession session) {
        if (command == null || command.clientRequestId() == null || command.operation() == null) throw invalid();
        String key = command.clientRequestId().toString();
        String hash = fingerprint(command);
        store.reserve(owner, key, hash);
        var prior = store.lookup(owner, key);
        if (!prior.fingerprint().equals(hash)) throw new ApiException(ErrorCode.REQUEST_CONFLICT);
        if (prior.receipt() != null) return read(prior.receipt(), Result.class);

        boolean create = command.id() == null;
        String id = create ? UUID.randomUUID().toString() : command.id().toString();
        Long base = command.baseVersion();
        if (create) {
            if (command.operation() != Operation.SAVE || base != null) throw invalid();
        } else {
            if (base == null || base < 1) throw invalid();
            var current = store.current(owner, id);
            if (current == null) throw new ApiException(ErrorCode.NOT_FOUND);
            if (current.version() != base) throw new ApiException(ErrorCode.ITINERARY_CONFLICT);
        }

        switch (command.operation()) {
            case SAVE -> {
                if (command.selection()!=null && command.selection().liveSelection()!=null) {
                    var snapshot = com.railflow.rail.LiveOptions.selected(session,command.selection().liveSelection());
                    if (snapshot==null) throw new ApiException(ErrorCode.VALIDATION_FAILED,"方案已失效，请重新查询并采用");
                    saveLive(owner,id,base,snapshot);
                } else save(owner, id, base, command.selection());
            }
            case RENAME -> changed(store.rename(owner, id, base, checkedName(command.name())));
            case DELETE -> changed(store.delete(owner, id, base));
        }
        var current = store.current(owner, id);
        var result = current == null ? new Result(id, base, null, true)
                : new Result(id, current.version(), current.updatedAt().toString(), false);
        store.finish(owner, key, json.valueToTree(result).toString());
        return result;
    }

    private void saveLive(long owner, String id, Long base, ObjectNode snapshot) {
        var conditions = snapshot.path("conditions");
        var dataset = datasets.resolve(conditions.path("datasetVersion").asText());
        var directory = cities.load(dataset.row());
        var ordered = new java.util.ArrayList<CityCatalog.City>();
        for (var node : conditions.path("nodes")) {
            var city = directory.cities().get(node.path("cityId").asText());
            if (city==null) throw invalid();
            ordered.add(city.city());
        }
        snapshot.set("cities",json.valueToTree(ordered));
        snapshot.set("dataset",json.valueToTree(datasets.toDto(dataset)));
        snapshot.put("intent","动态铁路行程");
        String route = ordered.get(0).name() + " → " + ordered.get(ordered.size()-1).name();
        String date = conditions.path("departureDate").asText();
        if (base==null) store.create(owner,id,route,date,snapshot.toString());
        else changed(store.save(owner,id,base,route,date,snapshot.toString()));
    }

    private void save(long owner, String id, Long base, Selection selection) {
        if (selection == null || selection.conditions() == null || selection.plan() == null) throw invalid();
        var request = selection.conditions();
        // DecimalNode equality ignores trailing zeroes dropped by the browser for station coordinates.
        JsonNode expected = json.valueToTree(selection.plan());
        var plan = planner.verifySelection(request, candidate -> expected.equals(json.valueToTree(candidate)));
        var resolved = datasets.resolve(plan.datasetVersion());
        var directory = cities.load(resolved.row());
        List<CityCatalog.City> ordered = plan.nodes().stream().map(n -> directory.cities().get(n.cityId()).city()).toList();
        var shapes = new LinkedHashMap<String, MvpDtos.SegmentGeometry>();
        for (var leg : plan.legs()) {
            int index = 0;
            for (var train : leg.trains()) {
                var trip = train.trip();
                shapes.put(leg.index() + "-" + index++, geometry.segment(plan.datasetVersion(), trip.tripId(),
                        train.referenceServiceDate().toString(), trip.from().stopId(), trip.to().stopId(),
                        String.valueOf(trip.boardSequence()), String.valueOf(trip.alightSequence())));
            }
        }
        var snapshot = json.createObjectNode();
        ObjectNode conditions = json.valueToTree(request);
        // DecimalNode can encode 40 as 4E+1. Keep validated minute/day counts as JSON integers.
        conditions.put("minimumTransferMinutes", request.minimumTransferMinutes().intValueExact());
        for (int i = 0; i < request.nodes().size(); i++) {
            var stay = request.nodes().get(i).stayDays();
            if (stay != null) {
                ((ObjectNode) conditions.get("nodes").get(i)).put("stayDays", stay.intValueExact());
            }
        }
        snapshot.set("conditions", conditions);
        snapshot.set("plan", json.valueToTree(plan));
        snapshot.set("cities", json.valueToTree(ordered));
        snapshot.set("dataset", json.valueToTree(datasets.toDto(resolved)));
        snapshot.set("geometry", json.valueToTree(shapes));
        snapshot.put("preference", selection.preference());
        snapshot.put("suggestedRegion", selection.suggestedRegion());
        snapshot.put("explanation", selection.explanation());
        snapshot.put("intent", selection.intent());
        String route = ordered.get(0).name() + " → " + ordered.get(ordered.size() - 1).name();
        String date = plan.departureDate().toString();
        if (base == null) store.create(owner, id, route, date, snapshot.toString());
        else changed(store.save(owner, id, base, route, date, snapshot.toString()));
    }

    static String checkedName(String raw) {
        if (raw == null) throw invalid();
        String name = com.railflow.common.Params.trimUnicodeWhitespace(raw);
        if (name.isEmpty() || name.codePointCount(0, name.length()) > 40) throw invalid();
        return name;
    }

    private static void changed(int count) {
        if (count != 1) throw new ApiException(ErrorCode.ITINERARY_CONFLICT);
    }

    private static ApiException invalid() {
        return new ApiException(ErrorCode.VALIDATION_FAILED);
    }

    private String fingerprint(Command command) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(command)));
        } catch (NoSuchAlgorithmException | JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private <T> T read(String value, Class<T> type) {
        try {
            return json.readValue(value, type);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("保存的行程数据无法读取");
        }
    }
}
