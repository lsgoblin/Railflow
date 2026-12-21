package com.railflow.rail;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.JsonDeserializer;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;
import com.fasterxml.jackson.databind.deser.std.NumberDeserializers.BigDecimalDeserializer;
import com.railflow.common.ApiException;
import com.railflow.common.ErrorCode;
import com.railflow.common.Params;
import com.railflow.rail.RailTimetable.Boarding;
import com.railflow.rail.RailTimetable.Ride;
import com.railflow.rail.dto.MvpDtos;
import com.railflow.rail.model.DatasetRow;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

@Service
@Profile("web")
public class CityPlanner {

    private static final Logger LOG = LoggerFactory.getLogger(CityPlanner.class);
    private static final String NO_ROUTE = "NO_ROUTE";
    private static final int COMPARISON_LIMIT = 4;
    private static final Comparator<Path> PATH_ORDER = Comparator.comparingInt(Path::targetRank)
            .thenComparingLong(Path::firstDeparture);
    private final DatasetResolver datasets;
    private final CityCatalog catalog;
    private final RailTimetable timetable;

    public CityPlanner(DatasetResolver datasets, CityCatalog catalog, RailTimetable timetable) {
        this.datasets = datasets;
        this.catalog = catalog;
        this.timetable = timetable;
    }

    public Plan plan(Request request) {
        return plan(request, false, false, false, null).plan();
    }

    public ComparablePlans comparablePlans(Request request) {
        var result = plan(request, false, false, true, null);
        return new ComparablePlans(result.plan(), result.candidates());
    }

    static ComparablePlans ranked(ComparablePlans plans, String rank) {
        Comparator<Candidate> order = switch (rank) {
            case "" -> null;
            case "TIME" -> Comparator.comparingLong(c -> c.metrics().travelSeconds());
            case "WAIT" -> Comparator.comparingLong(c -> c.metrics().waitSeconds());
            case "GDC" -> Comparator.comparingDouble(c -> -(double) c.metrics().matched() / c.metrics().trains());
            default -> throw invalid("不支持的候选排序");
        };
        if (order == null || plans.candidates().isEmpty()) return plans;
        var sorted = plans.candidates().stream().sorted(order).toList();
        return new ComparablePlans(sorted.get(0).plan(), sorted);
    }

    /** Validate against the same search space as the two producers, never substitute the first plan. */
    public Plan verifySelection(Request request, java.util.function.Predicate<Plan> matches) {
        var result = plan(request, false, true, true, null);
        if (result.alternative() != null && matches.test(result.alternative())) return result.alternative();
        for (Candidate candidate : result.candidates()) {
            if (matches.test(candidate.plan())) return candidate.plan();
        }
        throw invalid("方案与行程条件不一致，请重新计算");
    }

    DetailedPlan planForTool(Request request, boolean recommend, Runnable checkActive) {
        return plan(request, true, recommend, false, checkActive);
    }

    private DetailedPlan plan(Request request, boolean diagnoseConnection, boolean recommend, boolean compare,
                              Runnable checkActive) {
        if (request == null || request.nodes() == null || request.nodes().size() < 2) {
            throw invalid("行程至少需要两个城市节点");
        }
        String version = Params.requireText(request.datasetVersion(), "datasetVersion", 64);
        LocalDate departure = Params.requireIsoDate(request.departureDate(), "departureDate");
        LocalDate reference = Params.requireIsoDate(request.referenceDate(), "referenceDate");
        if (departure.getYear() < 1 || departure.getYear() > 9999) {
            throw invalid("departureDate 年份超出范围");
        }
        int minimumTransfer = positiveInteger(request.minimumTransferMinutes(), "minimumTransferMinutes");
        DepartureWindow window = request.firstDepartureWindow();
        if (window != null) window.validate();
        var resolved = datasets.resolve(version);
        DatasetRow dataset = resolved.row();
        datasets.requireCoverage(dataset, reference);
        var directory = catalog.load(dataset);
        var nodes = new ArrayList<Visit>();
        for (int i = 0; i < request.nodes().size(); i++) {
            NodeInput node = request.nodes().get(i);
            if (node == null) {
                throw invalid("城市节点不能为空");
            }
            String id = Params.requireText(node.cityId(), "cityId", 64);
            var city = directory.requireCity(id);
            boolean intermediate = i > 0 && i < request.nodes().size() - 1;
            int stay = 0;
            if (intermediate) {
                stay = node.stayDays() == null ? 1 : positiveInteger(node.stayDays(), "stayDays");
            } else if (node.stayDays() != null && node.stayDays().signum() != 0) {
                positiveInteger(node.stayDays(), "stayDays");
            }
            var arrivals = candidates(city, node.arrivalStopId());
            var departures = candidates(city, node.departureStopId());
            nodes.add(new Visit(new Node(id, node.arrivalStopId() == null ? null : arrivals.get(0),
                    node.departureStopId() == null ? null : departures.get(0), stay), arrivals, departures));
        }
        long offset = ChronoUnit.DAYS.between(reference, departure);
        var calendar = datasets.calendar(dataset);
        if (offset != 0 && reference.isAfter(calendar.info.reliableEnd())) {
            throw invalid("推算只支持自然出发日期");
        }
        var schedule = timetable.load(dataset.id, calendar);
        var planningEnd = offset == 0 ? calendar.info.planningEnd() : calendar.info.reliableEnd();
        var groups = directory.stopCodesByGroup();
        var crossStation = CrossStationTransfers.load(resolved, directory);
        var search = new Search(schedule, nodes, planningEnd, minimumTransfer * 60L, groups, crossStation, window);
        Attempt attempt = search.from(0, reference);
        // Diagnostic only: an onward chain from the arrival day can prove that connections blocked this query.
        boolean blockedConnection = diagnoseConnection && NO_ROUTE.equals(attempt.reason())
                && attempt.paths().isEmpty()
                && new Search(schedule, nodes.subList(0, 2), planningEnd, 0, groups, crossStation, true,
                        window, null, null)
                        .from(0, reference).reason() == null;
        Plan primary = describe(attempt, version, departure, reference, offset, nodes, directory, search);
        Plan alternative = null;
        if (recommend && attempt.reason() == null) {
            // A second valid option seeks more transfer slack, or a later first train for a direct itinerary.
            var slack = primary.legs().stream().flatMap(leg -> leg.connections().stream())
                    .mapToLong(connection -> connection.availableSeconds() - connection.transferSeconds()).min();
            var comparison = new Search(schedule, nodes, planningEnd,
                    slack.isPresent() ? slack.getAsLong() + 1 : minimumTransfer * 60L, groups, crossStation,
                    false, window, slack.isPresent() ? null : attempt.paths().get(0).firstDeparture(), checkActive)
                    .from(0, reference);
            if (comparison.reason() == null) {
                // Report the user's transfer threshold, not the stricter search used to find this option.
                alternative = describe(comparison, version, departure, reference, offset, nodes, directory, search);
            }
        }
        var candidates = new ArrayList<Candidate>();
        if (compare && attempt.reason() == null) {
            candidates.add(candidate(primary, attempt));
            for (Attempt option : search.alternatives(reference, attempt)) {
                candidates.add(candidate(describe(option, version, departure, reference, offset, nodes, directory, search), option));
            }
        }
        return new DetailedPlan(primary, blockedConnection, alternative, List.copyOf(candidates));
    }

    private static Candidate candidate(Plan plan, Attempt attempt) {
        var key = new StringBuilder().append(plan.datasetVersion().length()).append(':').append(plan.datasetVersion())
                .append('|').append(plan.departureDate()).append('|').append(plan.referenceDate());
        for (var leg : attempt.rideKeys()) {
            key.append('|');
            for (RideKey part : leg) {
                key.append(part.tripId().length()).append(':').append(part.tripId()).append(':')
                        .append(part.serviceDate()).append(':').append(part.board()).append(':').append(part.alight()).append(';');
            }
        }
        return new Candidate(UUID.nameUUIDFromBytes(key.toString().getBytes(StandardCharsets.UTF_8)).toString(), plan);
    }

    private static Plan describe(Attempt attempt, String version, LocalDate departure, LocalDate reference,
                                 long offset, List<Visit> nodes, CityCatalog.Snapshot directory, Search search) {
        List<Leg> legs = new ArrayList<>();
        for (int i = 0; i < attempt.paths().size(); i++) {
            Path path = attempt.paths().get(i);
            List<Train> trains = new ArrayList<>();
            var rides = path.rides();
            var connections = new ArrayList<Connection>();
            for (int j = 0; j < rides.size(); j++) {
                Ride ride = rides.get(j);
                LocalDate serviceDay = ride.boarding().run().serviceDate();
                LocalDate displayDay = serviceDay.plusDays(offset);
                var from = directory.stations().get(ride.boarding().stop().stopId);
                var to = directory.stations().get(ride.to().stopId);
                trains.add(new Train(serviceDay, from.cityId(), to.cityId(), ride.summary(),
                        ServiceDateTimes.dateTime(displayDay, ride.boarding().stop().departureSeconds),
                        ServiceDateTimes.dateTime(displayDay, ride.to().arrivalSeconds), from.station(), to.station()));
                if (j > 0) {
                    connections.add(search.connection(rides.get(j - 1), ride));
                }
            }
            legs.add(new Leg(i, nodes.get(i).node().cityId(), nodes.get(i + 1).node().cityId(),
                    connections.size(), List.copyOf(trains), List.copyOf(connections)));
        }
        return new Plan(version, departure, reference, offset, nodes.stream().map(Visit::node).toList(),
                List.copyOf(legs), attempt.failureIndex(), attempt.reason());
    }

    private static List<String> candidates(CityCatalog.CityDetail city, String requested) {
        if (requested == null) {
            return city.stations().stream().map(s -> s.station().stopId()).toList();
        }
        String stopId = Params.requireText(requested, "stopId", 128);
        if (city.stations().stream().noneMatch(s -> s.station().stopId().equals(stopId))) {
            throw invalid("指定车站不属于节点城市 " + city.city().name());
        }
        return List.of(stopId);
    }

    private static ApiException invalid(String message) {
        return new ApiException(ErrorCode.VALIDATION_FAILED, message);
    }

    private static int positiveInteger(BigDecimal value, String parameter) {
        if (value != null) {
            try {
                int integer = value.intValueExact();
                if (integer > 0) {
                    return integer;
                }
            } catch (ArithmeticException ignored) {
                // Reject fractional or overflowing values without truncation.
            }
        }
        throw invalid(parameter + " 必须为正整数");
    }

    static class Search {
        private final RailTimetable.Snapshot schedule;
        private final List<Visit> nodes;
        private final LocalDate coverageEnd;
        private final long transferSeconds;
        private final Map<String, List<String>> codesByGroup;
        private final Map<String, Map<String, Integer>> crossStationSeconds;
        private final boolean probeConnections;
        private final DepartureWindow firstDepartureWindow;
        private final Long afterFirstDeparture;
        private final Runnable checkActive;
        private final Set<RideKey> excluded;
        private final Map<String, String> groupsByCode = new HashMap<>();
        private final Map<Step, Attempt> memo = new HashMap<>();

        Search(RailTimetable.Snapshot schedule, List<Visit> nodes, LocalDate coverageEnd, long transferSeconds,
               Map<String, List<String>> codesByGroup, Map<String, Map<String, Integer>> crossStationSeconds) {
            this(schedule, nodes, coverageEnd, transferSeconds, codesByGroup, crossStationSeconds, null);
        }

        Search(RailTimetable.Snapshot schedule, List<Visit> nodes, LocalDate coverageEnd, long transferSeconds,
               Map<String, List<String>> codesByGroup, Map<String, Map<String, Integer>> crossStationSeconds,
               DepartureWindow firstDepartureWindow) {
            this(schedule, nodes, coverageEnd, transferSeconds, codesByGroup, crossStationSeconds, false,
                    firstDepartureWindow, null, null);
        }

        private Search(RailTimetable.Snapshot schedule, List<Visit> nodes, LocalDate coverageEnd, long transferSeconds,
                       Map<String, List<String>> codesByGroup, Map<String, Map<String, Integer>> crossStationSeconds,
                       boolean probeConnections, DepartureWindow firstDepartureWindow, Long afterFirstDeparture,
                       Runnable checkActive) {
            this(schedule, nodes, coverageEnd, transferSeconds, codesByGroup, crossStationSeconds, probeConnections,
                    firstDepartureWindow, afterFirstDeparture, checkActive, Set.of());
        }

        private Search(RailTimetable.Snapshot schedule, List<Visit> nodes, LocalDate coverageEnd, long transferSeconds,
                       Map<String, List<String>> codesByGroup, Map<String, Map<String, Integer>> crossStationSeconds,
                       boolean probeConnections, DepartureWindow firstDepartureWindow, Long afterFirstDeparture,
                       Runnable checkActive, Set<RideKey> excluded) {
            this.schedule = schedule;
            this.nodes = nodes;
            this.coverageEnd = coverageEnd;
            this.transferSeconds = transferSeconds;
            this.codesByGroup = codesByGroup;
            this.crossStationSeconds = crossStationSeconds;
            this.probeConnections = probeConnections;
            this.firstDepartureWindow = firstDepartureWindow;
            this.afterFirstDeparture = afterFirstDeparture;
            this.checkActive = checkActive;
            this.excluded = excluded;
            codesByGroup.forEach((group, codes) -> {
                if (codes.size() > 1) {
                    codes.forEach(code -> groupsByCode.put(code, group));
                }
            });
        }

        List<Attempt> alternatives(LocalDate reference, Attempt primary) {
            var results = new ArrayList<Attempt>();
            var chosen = new HashSet<List<List<RideKey>>>();
            var explored = new HashSet<Set<RideKey>>();
            var pending = new PriorityQueue<>(Comparator
                    .comparingInt((Variation branch) -> branch.attempt().transfers())
                    .thenComparingInt(Variation::sequence));
            pending.add(new Variation(primary, Set.of(), 0));
            chosen.add(primary.rideKeys());
            int expanded = 0;
            while (!pending.isEmpty()) {
                var current = pending.remove();
                var key = current.attempt().rideKeys();
                if (chosen.add(key)) {
                    results.add(current.attempt());
                    if (results.size() == COMPARISON_LIMIT - 1) break;
                }
                // A duplicate route can still have different successors under this branch's exclusions.
                expanded++;
                for (var leg : key) {
                    for (RideKey ride : leg) {
                        var blocked = new HashSet<>(current.excluded());
                        blocked.add(ride);
                        if (!explored.add(blocked)) continue;
                        var option = new Search(schedule, nodes, coverageEnd, transferSeconds, codesByGroup,
                                crossStationSeconds, false, firstDepartureWindow, null, null, blocked).from(0, reference);
                        if (option.reason() == null) {
                            pending.add(new Variation(option, blocked, explored.size()));
                        }
                    }
                }
            }
            LOG.debug("Rail comparison: candidates={}, expandedBranches={}, replans={}", results.size() + 1, expanded,
                    explored.size());
            return results;
        }

        Attempt from(int index, LocalDate day) {
            if (index == nodes.size() - 1) {
                return new Attempt(List.of(), null, null, 0);
            }
            Step step = new Step(index, day);
            Attempt result = memo.get(step);
            if (result == null) {
                result = search(index, day);
                memo.put(step, result);
            }
            return result;
        }

        private Attempt search(int index, LocalDate day) {
            if (day.isAfter(coverageEnd)) {
                return new Attempt(List.of(), index, ErrorCode.DATE_OUTSIDE_COVERAGE.name(), 0);
            }
            long start = RailTimetable.midnight(day);
            long end = RailTimetable.midnight(day.plusDays(1));
            if (index == 0 && firstDepartureWindow != null) {
                end = start + firstDepartureWindow.endSecond();
                start += firstDepartureWindow.startSecond();
            }
            if (index == 0 && afterFirstDeparture != null) start = Math.max(start, afterFirstDeparture + 1);
            List<String> origins = nodes.get(index).departure();
            Map<String, Integer> targets = new HashMap<>();
            List<String> arrivals = nodes.get(index + 1).arrival();
            for (int i = 0; i < arrivals.size(); i++) {
                targets.put(arrivals.get(i), i);
            }

            Attempt best = new Attempt(List.of(), index, NO_ROUTE, 0);
            long lastArrival = arrivals.stream().mapToLong(code -> schedule.lastArrivals().getOrDefault(code, 0L))
                    .max().orElseThrow();
            if (lastArrival < start) {
                return best;
            }
            var destination = new Query(targets, lastArrival);
            for (String origin : origins) {
                Map<Destination, Path> options = new LinkedHashMap<>();
                scan(origin, null, start, end, destination, options, null);
                best = continueWith(index, options, best, 0);
                if (best.reason() == null && best.transfers() == 0) {
                    return best;
                }
            }
            // Any remaining candidate needs at least one transfer on this leg alone.
            if (best.reason() == null && best.transfers() == 1) {
                return best;
            }

            // Each round adds one train. Earlier arrivals reached in fewer rounds dominate at
            // transfer stations because they can wait for the very same onward departures.
            List<Frontier> frontiers = new ArrayList<>();
            for (String origin : origins) {
                var frontier = new Frontier(origin);
                scan(origin, null, start, end, destination, null, frontier);
                frontiers.add(frontier);
            }
            for (int transfers = 1; (best.reason() != null || transfers < best.transfers())
                    && frontiers.stream().anyMatch(f -> !f.next.isEmpty()); transfers++) {
                for (Frontier frontier : frontiers) {
                    Map<TransferPoint, Trace> current = frontier.next;
                    frontier.next = new LinkedHashMap<>();
                    Map<Destination, Path> options = new LinkedHashMap<>();
                    for (var entry : current.entrySet()) {
                        Trace previous = entry.getValue();
                        TransferPoint point = entry.getKey();
                        long arrival = previous.ride().arrival();
                        long earliest = probeConnections
                                ? RailTimetable.midnight(RailTimetable.day(arrival)) : arrival + transferSeconds;
                        for (String stop : codesByGroup.getOrDefault(point.group(), List.of(point.group()))) {
                            scan(stop, previous, earliest, destination.lastArrival() + 1, destination, options, frontier);
                        }
                        if (point.crossStationArrival() != null) {
                            for (var cross : crossStationSeconds.get(point.crossStationArrival()).entrySet()) {
                                long crossEarliest = probeConnections ? earliest : earliest + cross.getValue();
                                scan(cross.getKey(), previous, crossEarliest,
                                        destination.lastArrival() + 1, destination, options, frontier);
                            }
                        }
                    }
                    best = continueWith(index, options, best, transfers);
                    if (best.reason() == null && best.transfers() == transfers) {
                        return best;
                    }
                }
            }
            return best;
        }

        Connection connection(Ride previous, Ride next) {
            String arrival = previous.to().stopId;
            String departure = next.boarding().stop().stopId;
            String fromGroup = groupOf(arrival);
            String toGroup = groupOf(departure);
            boolean cross = !fromGroup.equals(toGroup);
            int seconds = cross ? crossStationSeconds.get(arrival).get(departure) : 0;
            return new Connection(arrival, departure, cross, seconds, transferSeconds,
                    next.boarding().departure() - previous.arrival(), cross ? "transfers.txt" : null);
        }

        private void scan(String from, Trace previous, long start, long end, Query query,
                          Map<Destination, Path> options, Frontier frontier) {
            String originGroup = groupOf(frontier == null ? from : frontier.origin);
            for (Boarding board : schedule.departures(from, start)) {
                if (checkActive != null) checkActive.run();
                if (board.departure() >= end || board.departure() > query.lastArrival()
                        || RailTimetable.day(board.departure()).isAfter(coverageEnd)) {
                    break;
                }
                if (board.stop().arrivalSeconds > board.stop().departureSeconds
                        || (previous != null && previous.ride().boarding().run() == board.run())) {
                    continue;
                }
                var calls = board.run().calls();
                for (int j = board.index() + 1; j < calls.size(); j++) {
                    var alight = calls.get(j);
                    if (alight.arrivalSeconds < calls.get(j - 1).departureSeconds
                            || alight.arrivalSeconds > alight.departureSeconds) {
                        break;
                    }
                    long arrival = board.run().midnight() + alight.arrivalSeconds;
                    if (arrival > query.lastArrival()) {
                        break;
                    }
                    if (groupOf(alight.stopId).equals(originGroup)) {
                        continue;
                    }
                    if (!excluded.isEmpty() && excluded.contains(new RideKey(board.stop().tripId,
                            board.run().serviceDate(), board.stop().stopSequence, alight.stopSequence))) {
                        continue;
                    }
                    Integer rank = query.targets().get(alight.stopId);
                    if (rank != null) {
                        if (options != null) {
                            var destination = new Destination(rank, RailTimetable.day(arrival));
                            long departure = previous == null ? board.departure() : previous.firstDeparture();
                            Path old = options.get(destination);
                            if (old == null || departure < old.firstDeparture()) {
                                var trace = new Trace(previous, new Ride(board, j, arrival), departure);
                                options.put(destination, new Path(rank, trace));
                            }
                        }
                    } else if (frontier != null) {
                        // Earlier arrivals at another group member may have different cross-station edges.
                        String crossStationArrival = crossStationSeconds.getOrDefault(alight.stopId, Map.of()).isEmpty()
                                ? null : alight.stopId;
                        var point = new TransferPoint(groupOf(alight.stopId), crossStationArrival);
                        if (arrival < frontier.earliest.getOrDefault(point, Long.MAX_VALUE)) {
                            frontier.earliest.put(point, arrival);
                            long departure = previous == null ? board.departure() : previous.firstDeparture();
                            frontier.next.put(point, new Trace(previous, new Ride(board, j, arrival), departure));
                        }
                    }
                }
            }
        }

        private String groupOf(String stopId) {
            return groupsByCode.getOrDefault(stopId, stopId);
        }

        private Attempt continueWith(int index, Map<Destination, Path> options, Attempt best, int transfers) {
            for (Path path : options.values().stream().sorted(PATH_ORDER).toList()) {
                LocalDate next = RailTimetable.day(path.arrival()).plusDays(nodes.get(index + 1).node().stayDays());
                Attempt rest = from(index + 1, next);
                if (rest.reason() == null) {
                    if (best.reason() != null || transfers + rest.transfers() < best.transfers()) {
                        best = rest.prepend(path, transfers);
                    }
                    if (best.transfers() == transfers) {
                        break;
                    }
                } else if (best.reason() != null && (rest.failureIndex() > best.failureIndex()
                        || (rest.failureIndex().equals(best.failureIndex())
                        && rest.reason().equals(NO_ROUTE) && !best.reason().equals(NO_ROUTE)))) {
                    best = rest.prepend(path, transfers);
                }
            }
            return best;
        }
    }

    private record Query(Map<String, Integer> targets, long lastArrival) {
    }

    private record Variation(Attempt attempt, Set<RideKey> excluded, int sequence) {
    }

    private record RideKey(String tripId, LocalDate serviceDate, int board, int alight) {
        static RideKey of(Ride ride) {
            var boarding = ride.boarding();
            return new RideKey(boarding.stop().tripId, boarding.run().serviceDate(), boarding.stop().stopSequence,
                    ride.to().stopSequence);
        }
    }

    private record TransferPoint(String group, String crossStationArrival) {
    }

    private static class Frontier {
        private final String origin;
        private final Map<TransferPoint, Long> earliest = new HashMap<>();
        private Map<TransferPoint, Trace> next = new LinkedHashMap<>();

        Frontier(String origin) {
            this.origin = origin;
        }
    }

    private record Step(int index, LocalDate day) {
    }

    private record Destination(int rank, LocalDate day) {
    }

    private record Trace(Trace previous, Ride ride, long firstDeparture) {
    }

    record Path(int targetRank, Trace end) {
        long firstDeparture() {
            return end.firstDeparture();
        }

        long arrival() {
            return end.ride().arrival();
        }

        List<Ride> rides() {
            var rides = new ArrayList<Ride>();
            for (Trace trace = end; trace != null; trace = trace.previous()) {
                rides.add(trace.ride());
            }
            Collections.reverse(rides);
            return rides;
        }
    }

    record Visit(Node node, List<String> arrival, List<String> departure) {
    }

    record Attempt(List<Path> paths, Integer failureIndex, String reason, int transfers) {
        List<List<RideKey>> rideKeys() {
            return paths.stream().map(path -> path.rides().stream().map(RideKey::of).toList()).toList();
        }

        Attempt prepend(Path path, int legTransfers) {
            List<Path> parts = new ArrayList<>();
            parts.add(path);
            parts.addAll(paths);
            return new Attempt(List.copyOf(parts), failureIndex, reason, legTransfers + transfers);
        }
    }

    public record Node(String cityId, String arrivalStopId, String departureStopId, Integer stayDays) {
    }

    public record NodeInput(String cityId, String arrivalStopId, String departureStopId, BigDecimal stayDays) {
    }

    public record Request(String datasetVersion, String departureDate, String referenceDate,
                          @JsonDeserialize(using = TransferMinutesDeserializer.class) BigDecimal minimumTransferMinutes,
                          List<NodeInput> nodes,
                          @JsonInclude(JsonInclude.Include.NON_NULL) DepartureWindow firstDepartureWindow) {
        static final int DEFAULT_TRANSFER_MINUTES = 30;

        public Request {
            if (referenceDate == null) referenceDate = departureDate;
            if (minimumTransferMinutes == null) {
                minimumTransferMinutes = BigDecimal.valueOf(DEFAULT_TRANSFER_MINUTES);
            }
        }

        public Request(String datasetVersion, String departureDate, String referenceDate,
                       BigDecimal minimumTransferMinutes, List<NodeInput> nodes) {
            this(datasetVersion, departureDate, referenceDate, minimumTransferMinutes, nodes, null);
        }
    }

    static final class TransferMinutesDeserializer extends JsonDeserializer<BigDecimal> {
        @Override
        public BigDecimal deserialize(JsonParser parser, DeserializationContext context) throws IOException {
            BigDecimal value = BigDecimalDeserializer.instance.deserialize(parser, context);
            if (value == null) {
                return context.reportInputMismatch(BigDecimal.class, "minimumTransferMinutes 必须为正整数");
            }
            return value;
        }
    }

    public record DepartureWindow(String earliest, String latest) {
        private static final Pattern CLOCK = Pattern.compile("(?:[01][0-9]|2[0-3]):[0-5][0-9]");

        void validate() {
            if ((earliest == null && latest == null) || !validClock(earliest) || !validClock(latest)
                    || (earliest != null && latest != null && earliest.compareTo(latest) > 0)) {
                throw invalid("首班车时间窗须为同一自然日内的北京时间 HH:mm");
            }
        }

        private static boolean validClock(String value) {
            return value == null || CLOCK.matcher(value).matches();
        }

        int startSecond() {
            return earliest == null ? 0 : LocalTime.parse(earliest).toSecondOfDay();
        }

        int endSecond() {
            return latest == null ? 86400 : LocalTime.parse(latest).toSecondOfDay() + 60;
        }
    }

    public record Train(LocalDate referenceServiceDate, String fromCityId, String toCityId, MvpDtos.TripSummary trip,
                        String departureDateTime, String arrivalDateTime, MvpDtos.Station fromStation,
                        MvpDtos.Station toStation) {
    }

    public record Connection(String arrivalStopId, String departureStopId, boolean crossStation,
                             int transferSeconds, long bufferSeconds, long availableSeconds, String source) {
    }

    public record Leg(int index, String fromCityId, String toCityId, int transfers, List<Train> trains,
                      List<Connection> connections) {
    }

    public record Plan(String datasetVersion, LocalDate departureDate, LocalDate referenceDate, long dateOffsetDays,
                       List<Node> nodes, List<Leg> legs, Integer failedLegIndex, String emptyReason) {
    }

    public record Candidate(String candidateId, Plan plan, Metrics metrics) {
        Candidate(String candidateId, Plan plan) {
            this(candidateId, plan, Metrics.of(plan));
        }
    }

    public record Metrics(long rideSeconds, long waitSeconds, long staySeconds, long travelSeconds,
                          int crossCount, int matched, int trains) {
        static Metrics of(Plan plan) {
            long ride = 0, wait = 0, stay = 0;
            int cross = 0, matched = 0, count = 0;
            OffsetDateTime previous = null;
            for (Leg leg : plan.legs()) {
                if (previous != null) {
                    stay += previous.until(OffsetDateTime.parse(leg.trains().get(0).departureDateTime()), ChronoUnit.SECONDS);
                }
                for (Train train : leg.trains()) {
                    var start = OffsetDateTime.parse(train.departureDateTime());
                    previous = OffsetDateTime.parse(train.arrivalDateTime());
                    ride += start.until(previous, ChronoUnit.SECONDS);
                    String name = train.trip().trainName();
                    if (name != null && !name.isBlank() && "GDC".indexOf(name.charAt(0)) >= 0) matched++;
                    count++;
                }
                for (Connection connection : leg.connections()) {
                    wait += connection.availableSeconds();
                    if (connection.crossStation()) cross++;
                }
            }
            return new Metrics(ride, wait, stay, ride + wait, cross, matched, count);
        }
    }

    public record ComparablePlans(@JsonUnwrapped Plan plan, List<Candidate> candidates) {
    }

    record DetailedPlan(Plan plan, boolean blockedConnection, Plan alternative, List<Candidate> candidates) {
    }
}
