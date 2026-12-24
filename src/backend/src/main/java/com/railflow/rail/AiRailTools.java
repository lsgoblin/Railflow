package com.railflow.rail;

import com.railflow.common.ApiException;
import com.railflow.common.ErrorCode;
import com.railflow.common.Params;
import com.railflow.rail.CityPlanner.NodeInput;
import com.railflow.rail.CityPlanner.Plan;
import com.railflow.rail.CityPlanner.Request;
import com.railflow.rail.dto.MvpDtos.SegmentGeometry;
import java.net.SocketTimeoutException;
import java.sql.SQLTimeoutException;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import java.util.function.ToIntFunction;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.stereotype.Service;

@Service
@Profile("web")
public class AiRailTools {
    private static final Logger LOG = LoggerFactory.getLogger(AiRailTools.class);
    private final DatasetResolver datasets;
    private final CityCatalog catalog;
    private final CityPlanner planner;
    private final GeometryService geometry;

    public AiRailTools(DatasetResolver datasets, CityCatalog catalog, CityPlanner planner, GeometryService geometry) {
        this.datasets = datasets;
        this.catalog = catalog;
        this.planner = planner;
        this.geometry = geometry;
    }

    /** The server round supplies confirmed scope, current-version lookup and lifecycle checks. */
    public Turn open(String requestId, long itineraryVersion, Operation operation, Boundary boundary,
                     String datasetVersion, Set<String> directoryQueries, LongSupplier currentVersion,
                     Runnable checkActive, Consumer<Tool> beforeDispatch) {
        if (itineraryVersion < 0 || operation == null || boundary == null || directoryQueries == null) {
            throw invalid();
        }
        if ((operation == Operation.QUERY || operation == Operation.COMPARE) && boundary != Boundary.QUERY_ONLY) {
            throw denied();
        }
        return new Turn(Params.requireText(requestId, "requestId", 128), itineraryVersion, operation, boundary,
                Params.requireText(datasetVersion, "datasetVersion", 64),
                directoryQueries.stream().map(AiRailTools::queryText).collect(Collectors.toUnmodifiableSet()),
                Objects.requireNonNull(currentVersion), Objects.requireNonNull(checkActive),
                Objects.requireNonNull(beforeDispatch));
    }

    public final class Turn {
        private final String requestId;
        private final long itineraryVersion;
        private final Operation operation;
        private final Boundary boundary;
        private final String datasetVersion;
        private final Set<String> directoryQueries;
        private final LongSupplier currentVersion;
        private final Runnable checkActive;
        private final Consumer<Tool> beforeDispatch;
        private final List<Call> calls = new ArrayList<>();
        private List<Request> authorizedPlans = List.of();
        private List<CityPlanner.Candidate> options = List.of();

        public List<CityPlanner.Candidate> options() {
            return options;
        }

        private int nextPlan;
        private Outcome lastPlanOutcome;

        private Turn(String requestId, long itineraryVersion, Operation operation, Boundary boundary,
                     String datasetVersion, Set<String> directoryQueries, LongSupplier currentVersion,
                     Runnable checkActive, Consumer<Tool> beforeDispatch) {
            this.requestId = requestId;
            this.itineraryVersion = itineraryVersion;
            this.operation = operation;
            this.boundary = boundary;
            this.datasetVersion = datasetVersion;
            this.directoryQueries = directoryQueries;
            this.currentVersion = currentVersion;
            this.checkActive = checkActive;
            this.beforeDispatch = beforeDispatch;
        }

        /** Bind once, after resolving first-query conditions and allowed alternatives against the directory. */
        public synchronized void authorizeRail(Request primary, ContinueWhen continueWhen,
                                               List<Alternative> alternatives) {
            requireRailOperation();
            requireCurrent();
            if (!authorizedPlans.isEmpty() || primary == null || !datasetVersion.equals(primary.datasetVersion())) {
                throw denied();
            }
            if (primary.nodes() == null || primary.nodes().size() < 2
                    || primary.nodes().stream().anyMatch(Objects::isNull)) {
                throw invalid();
            }
            var first = new Request(datasetVersion,
                    dateText(Params.requireIsoDate(primary.departureDate(), "departureDate"), "departureDate"),
                    dateText(Params.requireIsoDate(primary.referenceDate(), "referenceDate"), "referenceDate"),
                    primary.minimumTransferMinutes(), List.copyOf(primary.nodes()), primary.firstDepartureWindow());
            var plans = new ArrayList<Request>();
            plans.add(first);
            if (continueWhen == ContinueWhen.NO_MATCH) {
                if (alternatives == null || alternatives.stream().anyMatch(Objects::isNull)) {
                    throw invalid();
                }
                for (Alternative alternative : alternatives) {
                    Request next = alternative(first, alternative);
                    if (!plans.contains(next)) {
                        plans.add(next);
                    }
                }
            }
            authorizedPlans = List.copyOf(plans);
        }

        public synchronized Receipt lookup(String query) {
            requireRailOperation();
            requireCurrent();
            String q = queryText(query);
            if (!directoryQueries.contains(q)) {
                throw denied();
            }
            prepareDispatch(Tool.DIRECTORY_LOOKUP);
            var result = execute(() -> catalog.load(datasets.resolve(datasetVersion).row()).search(q));
            List<CityCatalog.Location> matches = result.value() == null ? List.of() : result.value();
            Outcome outcome = result.failure() != null ? result.failure() : switch (matches.size()) {
                case 0 -> Outcome.NO_MATCH;
                case 1 -> Outcome.UNIQUE_MATCH;
                default -> Outcome.AMBIGUOUS;
            };
            record(Tool.DIRECTORY_LOOKUP, outcome, q, null, null, result.errorCode());
            requireCurrent();
            return receipt(outcome, result.errorCode(), null, null, null, matches, List.of(), null);
        }

        /** Count of distinct bound requests, including the primary. Eligibility is checked per dispatch. */
        public synchronized int authorizedRailQueryCount() {
            requireRailOperation();
            requireCurrent();
            return authorizedPlans.size();
        }

        /** Read the immutable request for the next eligible dispatch without spending budget or advancing. */
        public synchronized Request railRequestForDispatch(int index) {
            requireRailOperation();
            requireCurrent();
            if (index < 0 || index != nextPlan || index >= authorizedPlans.size()
                    || (index > 0 && lastPlanOutcome != Outcome.NO_MATCH)) {
                throw denied();
            }
            return authorizedPlans.get(index);
        }

        /** Index 0 is the primary query. The server constructs each later query from one authorized group. */
        public synchronized Receipt plan(int index) {
            return plan(index, null);
        }

        public synchronized Receipt plan(int index, ToIntFunction<List<Plan>> choose) {
            return plan(index, null, choose);
        }

        public synchronized Receipt plan(int index, Integer totalDays, ToIntFunction<List<Plan>> choose) {
            Request query = railRequestForDispatch(index);
            prepareDispatch(Tool.RAIL_PLAN);
            nextPlan++;
            var result = execute(() -> planner.planForTool(query, choose != null, this::requireCurrent));
            Plan plan = result.value() == null ? null : result.value().plan();
            FailedLeg failedLeg = result.failure() == Outcome.DATE_OUTSIDE_COVERAGE
                    ? new FailedLeg(0, query.nodes().get(0).cityId(), query.nodes().get(1).cityId(), result.failure())
                    : plan == null ? null : failure(plan, result.value().blockedConnection());
            Outcome outcome = result.failure() != null ? result.failure()
                    : planOutcome(plan, failedLeg);
            lastPlanOutcome = outcome;
            record(Tool.RAIL_PLAN, outcome, null, query, null, result.errorCode());
            requireCurrent();
            if (plan == null || plan.legs().isEmpty()) {
                return receipt(outcome, result.errorCode(), query, plan, failedLeg, List.of(), List.of(), null);
            }
            if (outcome == Outcome.COMPLETE && choose != null) {
                options = result.value().candidates().stream().filter(option -> {
                    if (totalDays == null) return true;
                    var legs = option.plan().legs();
                    var trains = legs.get(legs.size() - 1).trains();
                    var arrival = java.time.OffsetDateTime.parse(trains.get(trains.size() - 1).arrivalDateTime());
                    return java.time.temporal.ChronoUnit.DAYS.between(option.plan().departureDate(),
                            arrival.toLocalDate()) < totalDays;
                }).toList();
                List<Plan> candidates = options.stream().map(CityPlanner.Candidate::plan).toList();
                // Keep the primary timing for the overrun explanation, never offer it as an alternative.
                int selected = candidates.isEmpty() ? -1 : choose.applyAsInt(candidates);
                requireCurrent();
                if (selected >= 0 && selected < candidates.size()) plan = candidates.get(selected);
            }

            var geometries = new ArrayList<GeometryFact>();
            String planVersion = UUID.randomUUID().toString();
            for (CityPlanner.Leg leg : plan.legs()) {
                for (CityPlanner.Train train : leg.trains()) {
                    var trip = train.trip();
                    var segment = new Segment(leg.index(), trip.tripId(), train.referenceServiceDate(),
                            trip.from().stopId(), trip.to().stopId(), trip.boardSequence(), trip.alightSequence());
                    requireCurrent();
                    prepareDispatch(Tool.RAIL_GEOMETRY);
                    var shape = execute(() -> geometry.segment(datasetVersion, segment.tripId(),
                            segment.referenceServiceDate().toString(), segment.fromStopId(), segment.toStopId(),
                            Integer.toString(segment.boardSequence()), Integer.toString(segment.alightSequence())));
                    Outcome geometryOutcome = geometryOutcome(shape);
                    record(Tool.RAIL_GEOMETRY, geometryOutcome, null, null, segment, shape.errorCode());
                    requireCurrent();
                    geometries.add(new GeometryFact(segment, geometryOutcome, shape.value(), shape.errorCode()));
                    if (shape.failure() != null) {
                        Outcome receiptOutcome = failedLeg == null ? geometryOutcome : outcome;
                        ErrorCode receiptError = failedLeg == null ? shape.errorCode() : null;
                        return receipt(receiptOutcome, receiptError, query, plan, failedLeg, List.of(), geometries,
                                planVersion);
                    }
                    if (geometryOutcome == Outcome.GEOMETRY_MISSING && outcome == Outcome.COMPLETE) {
                        outcome = Outcome.GEOMETRY_MISSING;
                    }
                }
            }
            return receipt(outcome, null, query, plan, failedLeg, List.of(), geometries, planVersion);
        }

        public synchronized List<Call> calls() {
            return List.copyOf(calls);
        }

        private void prepareDispatch(Tool tool) {
            beforeDispatch.accept(tool);
            requireCurrent();
        }

        private void requireCurrent() {
            checkActive.run();
            if (currentVersion.getAsLong() != itineraryVersion) {
                throw new ApiException(ErrorCode.AI_ITINERARY_VERSION_MISMATCH);
            }
        }

        private void requireRailOperation() {
            switch (operation) {
                case CREATE, MODIFY, QUERY, COMPARE -> { }
                default -> throw denied();
            }
        }

        private void record(Tool tool, Outcome outcome, String query, Request planRequest,
                            Segment segment, ErrorCode errorCode) {
            calls.add(new Call(calls.size() + 1, tool, outcome, query, planRequest, segment, errorCode));
        }

        private Receipt receipt(Outcome outcome, ErrorCode errorCode, Request query, Plan plan, FailedLeg failedLeg,
                                List<CityCatalog.Location> matches, List<GeometryFact> geometries, String planVersion) {
            return new Receipt(requestId, itineraryVersion, operation, boundary, datasetVersion, planVersion, outcome,
                    errorCode, query == null ? null : query.departureDate(), query == null ? null : query.referenceDate(),
                    failedLeg, plan, List.copyOf(matches), List.copyOf(geometries), calls());
        }
    }

    public record LiveReceipt(Request request, LiveOptions.Batch batch) {}

    public static LiveReceipt live(LiveOptions options, jakarta.servlet.http.HttpSession session, Request primary,
                                   Alternative fallback, String seatType, boolean availableOnly, String rank) {
        LiveDirect.check(primary!=null && primary.nodes()!=null && primary.nodes().size()>=2
                && primary.nodes().stream().allMatch(Objects::nonNull));
        LiveDirect.check(options.currentVersion().equals(primary.datasetVersion()));
        Params.requireIsoDate(primary.departureDate(),"departureDate");
        Params.requireIsoDate(primary.referenceDate(),"referenceDate");
        var request = fallback==null ? primary : alternative(primary,fallback);
        var window = request.firstDepartureWindow();
        try {
            var nodes = request.nodes().stream().map(n -> new LiveDirect.Node(n.cityId(),n.arrivalStopId(),
                    n.departureStopId(),n.stayDays()==null ? null : n.stayDays().intValueExact())).toList();
            var input = new LiveDirect.Request(request.departureDate(),nodes,seatType,availableOnly,
                    request.minimumTransferMinutes().intValueExact(),window==null ? null : window.earliest(),
                    window==null ? null : window.latest());
            return new LiveReceipt(request,options.options(input,rank==null ? "" : rank,session));
        } catch (ArithmeticException e) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED);
        }
    }

    private static Request alternative(Request primary, Alternative alternative) {
        var nodes = new ArrayList<>(primary.nodes());
        if (alternative.origin() != null) {
            var old = nodes.get(0);
            String city = alternative.origin().cityId();
            nodes.set(0, new NodeInput(city, Objects.equals(city, old.cityId()) ? old.arrivalStopId() : null,
                    alternative.origin().stopId(), old.stayDays()));
        }
        if (alternative.destination() != null) {
            int end = nodes.size() - 1;
            var old = nodes.get(end);
            String city = alternative.destination().cityId();
            nodes.set(end, new NodeInput(city, alternative.destination().stopId(),
                    Objects.equals(city, old.cityId()) ? old.departureStopId() : null, old.stayDays()));
        }
        if (alternative.departureDate() == null) {
            return new Request(primary.datasetVersion(), primary.departureDate(), primary.referenceDate(),
                    primary.minimumTransferMinutes(), List.copyOf(nodes), primary.firstDepartureWindow());
        }
        String departure = dateText(alternative.departureDate(), "departureDate");
        LocalDate first = LocalDate.parse(primary.departureDate());
        LocalDate reference = LocalDate.parse(primary.referenceDate());
        long shift = ChronoUnit.DAYS.between(first, alternative.departureDate());
        LocalDate nextReference = reference.plusDays(shift);
        return new Request(primary.datasetVersion(), departure, dateText(nextReference, "referenceDate"),
                primary.minimumTransferMinutes(), List.copyOf(nodes), primary.firstDepartureWindow());
    }

    private static String dateText(LocalDate date, String parameter) {
        if (date.getYear() < 1 || date.getYear() > 9999) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED, parameter + " 年份超出范围");
        }
        return date.toString();
    }

    private static FailedLeg failure(Plan plan, boolean blockedConnection) {
        Integer index = plan.failedLegIndex();
        if (index == null) {
            return null;
        }
        Outcome reason = ErrorCode.DATE_OUTSIDE_COVERAGE.name().equals(plan.emptyReason())
                ? Outcome.DATE_OUTSIDE_COVERAGE
                : blockedConnection || index > 0 ? Outcome.UNCONNECTABLE : Outcome.NO_MATCH;
        return new FailedLeg(index, plan.nodes().get(index).cityId(), plan.nodes().get(index + 1).cityId(), reason);
    }

    private static Outcome planOutcome(Plan plan, FailedLeg failedLeg) {
        if (failedLeg == null) {
            return Outcome.COMPLETE;
        }
        if (failedLeg.outcome() == Outcome.DATE_OUTSIDE_COVERAGE || plan.legs().isEmpty()) {
            return failedLeg.outcome();
        }
        return Outcome.PARTIAL;
    }

    private static Outcome geometryOutcome(Result<SegmentGeometry> geometry) {
        if (geometry.failure() != null) {
            return geometry.failure() == Outcome.TIMEOUT ? Outcome.TIMEOUT : Outcome.SERVICE_FAILURE;
        }
        return "READY".equals(geometry.value().status()) ? Outcome.COMPLETE : Outcome.GEOMETRY_MISSING;
    }

    private static <T> Result<T> execute(Supplier<T> action) {
        try {
            return new Result<>(action.get(), null, null);
        } catch (ApiException ex) {
            Outcome outcome = switch (ex.code()) {
                case DATE_OUTSIDE_COVERAGE -> Outcome.DATE_OUTSIDE_COVERAGE;
                case VALIDATION_FAILED, NOT_FOUND -> Outcome.INVALID_ARGUMENT;
                default -> ex.code().httpStatus().value() == 504 ? Outcome.TIMEOUT : Outcome.SERVICE_FAILURE;
            };
            return new Result<>(null, outcome, ex.code());
        } catch (RuntimeException ex) {
            for (Throwable cause = ex; cause != null; cause = cause.getCause()) {
                if (cause instanceof QueryTimeoutException || cause instanceof SQLTimeoutException
                        || cause instanceof SocketTimeoutException || cause instanceof TimeoutException) {
                    return new Result<>(null, Outcome.TIMEOUT, null);
                }
            }
            LOG.warn("AI rail tool failed: {}", ex.getClass().getName());
            ErrorCode code = ex instanceof DataAccessException ? ErrorCode.DATABASE_UNAVAILABLE : ErrorCode.INTERNAL_ERROR;
            return new Result<>(null, Outcome.SERVICE_FAILURE, code);
        }
    }

    private static String queryText(String query) {
        return Params.requireText(Params.trimUnicodeWhitespace(query), "q", 64);
    }

    private static ApiException denied() {
        return new ApiException(ErrorCode.AI_TOOL_NOT_ALLOWED);
    }

    private static ApiException invalid() {
        return new ApiException(ErrorCode.VALIDATION_FAILED);
    }

    public enum Operation { CREATE, MODIFY, QUERY, COMPARE, EXPLAIN, ATTRACTIONS, GREETING, OUT_OF_SCOPE }
    public enum Boundary { QUERY_ONLY, ITINERARY_CHANGE }
    public enum ContinueWhen { NO_MATCH }
    public enum Tool { DIRECTORY_LOOKUP, RAIL_PLAN, RAIL_GEOMETRY }
    public enum Outcome {
        UNIQUE_MATCH, AMBIGUOUS, COMPLETE, NO_MATCH, UNCONNECTABLE, PARTIAL, DATE_OUTSIDE_COVERAGE,
        INVALID_ARGUMENT, SERVICE_FAILURE, TIMEOUT, GEOMETRY_MISSING
    }

    public record Endpoint(String cityId, String stopId) {
    }

    public record Alternative(LocalDate departureDate, Endpoint origin, Endpoint destination) {
    }

    public record FailedLeg(int index, String fromCityId, String toCityId, Outcome outcome) {
    }

    public record Segment(int legIndex, String tripId, LocalDate referenceServiceDate, String fromStopId,
                          String toStopId, int boardSequence, int alightSequence) {
    }

    public record Call(int sequence, Tool tool, Outcome outcome, String query, Request planRequest, Segment segment,
                       ErrorCode errorCode) {
    }

    public record GeometryFact(Segment segment, Outcome outcome, SegmentGeometry geometry, ErrorCode errorCode) {
    }

    public record Receipt(String requestId, long itineraryVersion, Operation operation, Boundary boundary,
                          String datasetVersion, String planVersion, Outcome outcome, ErrorCode errorCode,
                          String departureDate, String referenceDate, FailedLeg failedLeg, Plan plan,
                          List<CityCatalog.Location> matches, List<GeometryFact> geometries, List<Call> calls) {
    }

    private record Result<T>(T value, Outcome failure, ErrorCode errorCode) {
    }
}
