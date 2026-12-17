package com.railflow.rail;

import static com.railflow.rail.AiRailTools.Outcome.*;
import static com.railflow.rail.AiRailTools.Tool.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.railflow.common.ApiException;
import com.railflow.common.ErrorCode;
import com.railflow.importer.FixedPackage;
import com.railflow.rail.AiRailTools.Alternative;
import com.railflow.rail.AiRailTools.Boundary;
import com.railflow.rail.AiRailTools.Call;
import com.railflow.rail.AiRailTools.ContinueWhen;
import com.railflow.rail.AiRailTools.Endpoint;
import com.railflow.rail.AiRailTools.Operation;
import com.railflow.rail.AiRailTools.Tool;
import com.railflow.rail.AiRailTools.Turn;
import com.railflow.rail.CityPlanner.NodeInput;
import com.railflow.rail.CityPlanner.Request;
import com.railflow.rail.dto.MvpDtos;
import com.railflow.rail.mapper.DatasetMapper;
import com.railflow.rail.mapper.TimetableMapper;
import com.railflow.rail.mapper.TimetableMapper.ScheduledStop;
import com.railflow.rail.mapper.TimetableMapper.ServiceDay;
import com.railflow.rail.model.DatasetRow;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.QueryTimeoutException;

class AiRailToolsTest {
    private static final String VERSION = FixedPackage.RELEASE_NAME;
    private static final LocalDate DAY = LocalDate.of(2026, 11, 16);
    private static final LocalDate DEPARTURE = LocalDate.of(2026, 12, 1);
    private static final String G531 = "240000G53106";
    private static final String G3059 = "5l000G305901";
    private static final NodeInput BEIJING = new NodeInput("110000", null, "VNP", null);
    private static final NodeInput NANJING = new NodeInput("320100", "NKH", "NKH", null);
    private static final NodeInput SHANGHAI = new NodeInput("310000", "AOH", null, null);
    private static final NodeInput TIANJIN = new NodeInput("120000", "TIP", null, null);
    private final DatasetMapper datasetMapper = mock(DatasetMapper.class);
    private final TimetableMapper timetable = mock(TimetableMapper.class);
    private final GeometryService geometry = mock(GeometryService.class);
    private final AtomicLong version = new AtomicLong(7);
    private final List<ScheduledStop> stops = new ArrayList<>();
    private final List<ServiceDay> calendar = new ArrayList<>();
    private AiRailTools tools;

    @BeforeEach
    void setup() {
        var dataset = new DatasetRow();
        dataset.id = 1;
        dataset.versionName = VERSION;
        dataset.coverageStart = DAY.minusDays(1);
        dataset.coverageEnd = DAY.plusDays(1);
        when(datasetMapper.findByVersionName(VERSION)).thenReturn(dataset);
        when(datasetMapper.findActiveDatasetId()).thenReturn(1L);

        var beijing = city(BEIJING, "北京市",
                station("110000", "VNP", "北京南"), station("110000", "BXP", "北京西"));
        var nanjing = city(NANJING, "南京市", station("320100", "NKH", "南京南"));
        var shanghai = city(SHANGHAI, "上海市", station("310000", "AOH", "上海虹桥"));
        var tianjin = city(TIANJIN, "天津市", station("120000", "TIP", "天津"));
        var catalog = mock(CityCatalog.class);
        when(catalog.load(dataset)).thenReturn(new CityCatalog.Snapshot(1,
                Map.of("110000", beijing, "320100", nanjing, "310000", shanghai, "120000", tianjin),
                Map.of("VNP", beijing.stations().get(0), "BXP", beijing.stations().get(1),
                        "NKH", nanjing.stations().get(0), "AOH", shanghai.stations().get(0),
                        "TIP", tianjin.stations().get(0)), Map.of()));
        when(timetable.findStops(1)).thenReturn(stops);
        when(timetable.findServiceDays(1)).thenReturn(calendar);
        var datasets = new DatasetResolver(datasetMapper, timetable);
        tools = new AiRailTools(datasets, catalog, new CityPlanner(datasets, catalog, new RailTimetable(timetable)),
                geometry);
    }

    @Test
    void recordsLookupAndFixedHistoricalTripWithPlanAndRequestVersions() {
        g531();
        var turn = turn();
        assertEquals(UNIQUE_MATCH, turn.lookup("　VNP ").outcome());
        assertEquals(AMBIGUOUS, turn.lookup("北京").outcome());
        assertEquals(NO_MATCH, turn.lookup("未收录").outcome());
        turn.authorizeRail(request(DAY, BEIJING, NANJING), ContinueWhen.NO_MATCH, List.of(nextDay()));

        var receipt = turn.plan(0);
        assertEquals(COMPLETE, receipt.outcome());
        assertEquals("r1", receipt.requestId());
        assertEquals(7, receipt.itineraryVersion());
        assertEquals(VERSION, receipt.datasetVersion());
        assertNotNull(receipt.planVersion());
        assertEquals("2026-12-01", receipt.departureDate());
        assertEquals("2026-11-16", receipt.referenceDate());
        assertEquals(List.of(DIRECTORY_LOOKUP, DIRECTORY_LOOKUP, DIRECTORY_LOOKUP, RAIL_PLAN, RAIL_GEOMETRY),
                receipt.calls().stream().map(Call::tool).toList());
        assertEquals(List.of(1, 2, 3, 4, 5), receipt.calls().stream().map(Call::sequence).toList());
        var train = receipt.plan().legs().get(0).trains().get(0);
        assertEquals(G531, train.trip().tripId());
        assertEquals("2026-12-01T06:08:00+08:00", train.departureDateTime());
        assertEquals("2026-12-01T10:42:00+08:00", train.arrivalDateTime());
        var segment = receipt.geometries().get(0).segment();
        assertEquals("VNP", segment.fromStopId());
        assertEquals("NKH", segment.toStopId());
        assertEquals(1, segment.boardSequence());
        assertEquals(10, segment.alightSequence());
        verify(geometry).segment(VERSION, G531, DAY.toString(), "VNP", "NKH", "1", "10");
        assertDenied(() -> turn.railRequestForDispatch(1));
        assertDenied(() -> turn.plan(1));
    }

    @Test
    void onlyActualNoMatchUnlocksAlternativeWithBothDatesShifted() {
        g531();
        var turn = turn();
        turn.authorizeRail(request(DAY.minusDays(1), BEIJING, NANJING), ContinueWhen.NO_MATCH, List.of(nextDay()));
        assertDenied(() -> turn.plan(1));
        assertTrue(turn.calls().isEmpty());
        var first = turn.plan(0);
        assertEquals(NO_MATCH, first.outcome());
        assertNull(first.planVersion());
        var second = turn.plan(1);
        assertEquals(COMPLETE, second.outcome());
        assertEquals(DEPARTURE.plusDays(1).toString(), second.departureDate());
        assertEquals(DAY.toString(), second.referenceDate());
        assertEquals(first.plan().dateOffsetDays(), second.plan().dateOffsetDays());
        assertEquals(List.of(NO_MATCH, COMPLETE, COMPLETE), second.calls().stream().map(Call::outcome).toList());
        assertDenied(() -> turn.plan(1));
    }

    @Test
    void previewsOnlyNextAuthorizedRequestWithoutDispatchOrBudget() {
        g531();
        var budget = new ArrayList<Tool>();
        var turn = turn(() -> {}, budget::add);
        assertEquals(0, turn.authorizedRailQueryCount());
        assertDenied(() -> turn.railRequestForDispatch(0));
        var primary = request(DAY.minusDays(1), BEIJING, NANJING);
        turn.authorizeRail(primary, ContinueWhen.NO_MATCH,
                List.of(new Alternative(DEPARTURE, null, null), nextDay(), nextDay()));

        assertEquals(2, turn.authorizedRailQueryCount());
        assertDenied(() -> turn.railRequestForDispatch(-1));
        assertDenied(() -> turn.railRequestForDispatch(1));
        var first = turn.railRequestForDispatch(0);
        assertEquals(primary, first);
        assertSame(first, turn.railRequestForDispatch(0));
        assertThrows(UnsupportedOperationException.class, () -> first.nodes().clear());
        assertTrue(turn.calls().isEmpty());
        assertTrue(budget.isEmpty());

        var noMatch = turn.plan(0);
        assertEquals(NO_MATCH, noMatch.outcome());
        assertSame(first, noMatch.calls().get(0).planRequest());
        assertDenied(() -> turn.railRequestForDispatch(0));
        assertDenied(() -> turn.railRequestForDispatch(2));
        var alternative = turn.railRequestForDispatch(1);
        assertEquals(DEPARTURE.plusDays(1).toString(), alternative.departureDate());
        assertEquals(DAY.toString(), alternative.referenceDate());
        assertEquals(primary.nodes(), alternative.nodes());
        assertEquals(List.of(RAIL_PLAN), budget);
        assertEquals(noMatch.calls(), turn.calls());

        var found = turn.plan(1);
        assertEquals(COMPLETE, found.outcome());
        assertSame(alternative, found.calls().get(1).planRequest());
        assertDenied(() -> turn.railRequestForDispatch(1));
    }

    @Test
    void groupedEndpointAlternativePreservesMiddleNodesAndUnchangedDestination() {
        var turn = turn();
        var primary = request(DAY, BEIJING, NANJING, SHANGHAI);
        turn.authorizeRail(primary, ContinueWhen.NO_MATCH, List.of(
                new Alternative(DEPARTURE.plusDays(1), new Endpoint("120000", "TIP"), null)));
        assertEquals(NO_MATCH, turn.plan(0).outcome());
        var second = turn.plan(1);
        var actualRequest = second.calls().get(1).planRequest();
        assertEquals(new NodeInput("120000", null, "TIP", null), actualRequest.nodes().get(0));
        assertEquals(List.of(NANJING, SHANGHAI), actualRequest.nodes().subList(1, 3));
        assertEquals(primary.minimumTransferMinutes(), actualRequest.minimumTransferMinutes());
        assertEquals(DAY.plusDays(1).toString(), actualRequest.referenceDate());
    }

    @Test
    void anAlternativeForTheSameDateDoesNotRepeatTheQuery() {
        var turn = turn();
        var primary = new Request(VERSION, " " + DEPARTURE, DAY.toString(), BigDecimal.ONE,
                List.of(BEIJING, NANJING));
        turn.authorizeRail(primary, ContinueWhen.NO_MATCH, List.of(new Alternative(DEPARTURE, null, null)));
        assertEquals(NO_MATCH, turn.plan(0).outcome());
        assertDenied(() -> turn.plan(1));
        assertEquals(1, turn.calls().size());
    }

    @Test
    void missingGeometryKeepsRailFactsAndDoesNotUnlockAnAlternative() {
        trip(G3059, "G3059", "S75", null, DAY, "NKH", 1, "06:14", "AOH", 3, "07:29");
        stubGeometry(G3059, DAY, null, "NKH", "AOH", 1, 3);
        var turn = turn();
        turn.authorizeRail(request(DAY, NANJING, SHANGHAI), ContinueWhen.NO_MATCH, List.of(nextDay()));

        var result = turn.plan(0);
        assertEquals(GEOMETRY_MISSING, result.outcome());
        assertEquals("NO_SHAPE", result.geometries().get(0).geometry().reason());
        assertEquals(G3059, result.plan().legs().get(0).trains().get(0).trip().tripId());
        assertEquals(List.of(COMPLETE, GEOMETRY_MISSING), result.calls().stream().map(Call::outcome).toList());
        assertDenied(() -> turn.plan(1));
    }

    @Test
    void geometryTimeoutKeepsRailFactsAndTheActualCallOutcomes() {
        g531();
        when(geometry.segment(VERSION, G531, DAY.toString(), "VNP", "NKH", "1", "10"))
                .thenThrow(new QueryTimeoutException("fixture geometry timeout"));
        var turn = turn();
        turn.authorizeRail(request(DAY, BEIJING, NANJING), ContinueWhen.NO_MATCH, List.of(nextDay()));

        var result = turn.plan(0);
        assertEquals(TIMEOUT, result.outcome());
        assertNotNull(result.planVersion());
        assertEquals(G531, result.plan().legs().get(0).trains().get(0).trip().tripId());
        assertEquals(List.of(COMPLETE, TIMEOUT), result.calls().stream().map(Call::outcome).toList());
        assertDenied(() -> turn.railRequestForDispatch(1));
        assertDenied(() -> turn.plan(1));
    }

    @Test
    void partialAndDownstreamCoveragePreserveTheSameMatchedPrefix() {
        g531();
        var partial = turn();
        partial.authorizeRail(request(DAY, BEIJING, NANJING, TIANJIN), ContinueWhen.NO_MATCH, List.of(nextDay()));
        var first = partial.plan(0);
        assertEquals(PARTIAL, first.outcome());
        assertEquals(UNCONNECTABLE, first.failedLeg().outcome());
        assertEquals(1, first.failedLeg().index());
        assertEquals("120000", first.failedLeg().toCityId());
        assertEquals(1, first.geometries().size());
        assertDenied(() -> partial.plan(1));

        var outside = turn();
        var stay = new NodeInput("320100", "NKH", "NKH", BigDecimal.valueOf(2));
        outside.authorizeRail(request(DAY, BEIJING, stay, TIANJIN), null, List.of());
        var second = outside.plan(0);
        assertEquals(DATE_OUTSIDE_COVERAGE, second.outcome());
        assertEquals(1, second.failedLeg().index());
        assertEquals(first.plan().legs(), second.plan().legs());
    }

    @ParameterizedTest
    @CsvSource({"1,TIMEOUT", "2,TIMEOUT", "1,SERVICE_FAILURE", "2,SERVICE_FAILURE"})
    void keepsRailwayFailureAndPrefixWhenDerivedGeometryFails(int stayDays, AiRailTools.Outcome geometryOutcome) {
        g531();
        var geometryError = geometryOutcome == TIMEOUT ? new QueryTimeoutException("geometry timeout")
                : new DataAccessResourceFailureException("geometry unavailable");
        when(geometry.segment(VERSION, G531, DAY.toString(), "VNP", "NKH", "1", "10"))
                .thenThrow(geometryError);
        var turn = turn();
        var stay = new NodeInput("320100", "NKH", "NKH", BigDecimal.valueOf(stayDays));
        turn.authorizeRail(request(DAY, BEIJING, stay, TIANJIN), ContinueWhen.NO_MATCH, List.of(nextDay()));

        var result = turn.plan(0);
        var railwayOutcome = stayDays == 1 ? PARTIAL : DATE_OUTSIDE_COVERAGE;
        var failure = stayDays == 1 ? UNCONNECTABLE : DATE_OUTSIDE_COVERAGE;
        var geometryCode = geometryOutcome == SERVICE_FAILURE ? ErrorCode.DATABASE_UNAVAILABLE : null;
        assertEquals(railwayOutcome, result.outcome());
        assertNull(result.errorCode());
        assertEquals(new AiRailTools.FailedLeg(1, "320100", "120000", failure), result.failedLeg());
        assertEquals(G531, result.plan().legs().get(0).trains().get(0).trip().tripId());
        assertEquals(geometryOutcome, result.geometries().get(0).outcome());
        assertEquals(geometryCode, result.geometries().get(0).errorCode());
        assertEquals(List.of(railwayOutcome, geometryOutcome), result.calls().stream().map(Call::outcome).toList());
        assertEquals(geometryCode, result.calls().get(1).errorCode());
        assertDenied(() -> turn.plan(1));
    }

    @ParameterizedTest
    @ValueSource(strings = {"06:20", "06:40"})
    void identifiesARealConnectionBlockedByTimingWithoutChangingLegacyPlan(String onwardDeparture) {
        trip("first", "first", "first", null, DAY, "VNP", 1, "06:00", "TIP", 2, "06:30");
        trip("second", "second", "second", null, DAY, "TIP", 1, onwardDeparture, "NKH", 2, "07:00");
        var turn = turn();
        turn.authorizeRail(request(DAY, BEIJING, NANJING), ContinueWhen.NO_MATCH, List.of(nextDay()));
        var result = turn.plan(0);
        assertEquals(UNCONNECTABLE, result.outcome());
        assertEquals("NO_ROUTE", result.plan().emptyReason());
        assertEquals(0, result.failedLeg().index());
        assertDenied(() -> turn.plan(1));
        verifyNoInteractions(geometry);
    }

    @Test
    void distinguishesCoverageInvalidParametersTimeoutAndFailure() {
        var outside = turn();
        outside.authorizeRail(request(DAY.minusDays(2), BEIJING, NANJING), ContinueWhen.NO_MATCH, List.of(nextDay()));
        assertEquals(DATE_OUTSIDE_COVERAGE, outside.plan(0).outcome());
        assertDenied(() -> outside.plan(1));

        var invalid = turn();
        var mismatchedStation = new NodeInput("110000", null, "NKH", null);
        invalid.authorizeRail(request(DAY, mismatchedStation, NANJING), null, List.of());
        assertEquals(INVALID_ARGUMENT, invalid.plan(0).outcome());
        verifyNoInteractions(timetable);

        when(datasetMapper.findByVersionName(VERSION)).thenThrow(new QueryTimeoutException("fixture timeout"))
                .thenThrow(new DataAccessResourceFailureException("fixture database down"));
        var timeout = turn();
        timeout.authorizeRail(request(DAY, BEIJING, NANJING), ContinueWhen.NO_MATCH, List.of(nextDay()));
        assertEquals(TIMEOUT, timeout.plan(0).outcome());
        assertDenied(() -> timeout.plan(1));
        assertEquals(SERVICE_FAILURE, turn().lookup("VNP").outcome());
    }

    @Test
    void rejectsUnapprovedScopeAndStaleVersionBeforeDispatch() {
        var turn = turn();
        assertDenied(() -> turn.lookup("BXP"));
        assertDenied(() -> tools.open("r1", 7, Operation.QUERY, Boundary.ITINERARY_CHANGE, VERSION,
                Set.of(), version::get, () -> {}, tool -> {}));
        var greeting = tools.open("r1", 7, Operation.GREETING, Boundary.QUERY_ONLY, VERSION,
                Set.of("VNP"), version::get, () -> {}, tool -> {});
        assertDenied(() -> greeting.lookup("VNP"));
        turn.authorizeRail(request(DAY, BEIJING, NANJING), null, List.of(nextDay()));
        version.incrementAndGet();
        assertEquals(ErrorCode.AI_ITINERARY_VERSION_MISMATCH,
                assertThrows(ApiException.class, () -> turn.railRequestForDispatch(0)).code());
        assertEquals(ErrorCode.AI_ITINERARY_VERSION_MISMATCH,
                assertThrows(ApiException.class, () -> turn.plan(0)).code());
        assertTrue(turn.calls().isEmpty());
        verifyNoInteractions(timetable, geometry);
    }

    @Test
    void cancellationOrEditDuringExecutionRetainsLogAndStopsGeometryDispatch() {
        g531();
        var dataset = datasetMapper.findByVersionName(VERSION);
        for (boolean edit : List.of(false, true)) {
            version.set(7);
            var turn = turn(() -> {
                if (version.get() == 8 && !edit) {
                    throw new CancellationException();
                }
            }, tool -> {});
            turn.authorizeRail(request(DAY, BEIJING, NANJING), null, List.of());
            doAnswer(invocation -> {
                version.set(8);
                return dataset;
            }).when(datasetMapper).findByVersionName(VERSION);
            if (edit) {
                assertEquals(ErrorCode.AI_ITINERARY_VERSION_MISMATCH,
                        assertThrows(ApiException.class, () -> turn.plan(0)).code());
            } else {
                assertThrows(CancellationException.class, () -> turn.plan(0));
            }
            assertEquals(List.of(RAIL_PLAN), turn.calls().stream().map(Call::tool).toList());
            assertEquals(COMPLETE, turn.calls().get(0).outcome());
        }
        verifyNoInteractions(geometry);
    }

    @Test
    void budgetCanStopDerivedGeometryWithoutReportingServiceTimeout() {
        g531();
        var limit = new IllegalStateException("fixture budget exhausted");
        var turn = turn(() -> {}, tool -> {
            if (tool == RAIL_GEOMETRY) {
                throw limit;
            }
        });
        turn.authorizeRail(request(DAY, BEIJING, NANJING), null, List.of());
        assertSame(limit, assertThrows(IllegalStateException.class, () -> turn.plan(0)));
        assertEquals(List.of(RAIL_PLAN), turn.calls().stream().map(Call::tool).toList());
        verifyNoInteractions(geometry);
    }

    @Test
    void cancellationDuringDirectoryBudgetHookStopsDispatch() {
        var cancelled = new AtomicBoolean();
        var turn = turn(() -> {
            if (cancelled.get()) {
                throw new CancellationException();
            }
        }, tool -> cancelled.set(true));

        assertThrows(CancellationException.class, () -> turn.lookup("VNP"));
        assertTrue(turn.calls().isEmpty());
        verifyNoInteractions(datasetMapper);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1})
    void versionChangeDuringPlanBudgetHookStopsPrimaryAndAlternativeDispatch(int index) {
        var invalidate = new AtomicBoolean(index == 0);
        var turn = turn(() -> {}, tool -> {
            if (invalidate.get()) {
                version.incrementAndGet();
            }
        });
        turn.authorizeRail(request(DAY, BEIJING, NANJING), ContinueWhen.NO_MATCH, List.of(nextDay()));
        if (index == 1) {
            assertEquals(NO_MATCH, turn.plan(0).outcome());
            invalidate.set(true);
        }
        var callsBefore = turn.calls();
        clearInvocations(datasetMapper, timetable);

        assertEquals(ErrorCode.AI_ITINERARY_VERSION_MISMATCH,
                assertThrows(ApiException.class, () -> turn.plan(index)).code());
        assertEquals(callsBefore, turn.calls());
        verifyNoInteractions(datasetMapper, timetable, geometry);
    }

    @Test
    void versionChangeDuringGeometryBudgetHookStopsDerivedDispatch() {
        g531();
        var turn = turn(() -> {}, tool -> {
            if (tool == RAIL_GEOMETRY) {
                version.incrementAndGet();
            }
        });
        turn.authorizeRail(request(DAY, BEIJING, NANJING), null, List.of());

        assertEquals(ErrorCode.AI_ITINERARY_VERSION_MISMATCH,
                assertThrows(ApiException.class, () -> turn.plan(0)).code());
        assertEquals(List.of(RAIL_PLAN), turn.calls().stream().map(Call::tool).toList());
        verifyNoInteractions(geometry);
    }

    private Turn turn() {
        return turn(() -> {}, tool -> {});
    }

    private Turn turn(Runnable checkActive, Consumer<Tool> budget) {
        return tools.open("r1", 7, Operation.QUERY, Boundary.QUERY_ONLY, VERSION,
                Set.of("VNP", "北京", "未收录"), version::get, checkActive, budget);
    }

    private static void assertDenied(Runnable call) {
        assertEquals(ErrorCode.AI_TOOL_NOT_ALLOWED, assertThrows(ApiException.class, call::run).code());
    }

    private static Request request(LocalDate reference, NodeInput... nodes) {
        return new Request(VERSION, DEPARTURE.toString(), reference.toString(), BigDecimal.valueOf(30),
                List.of(nodes));
    }

    private static Alternative nextDay() {
        return new Alternative(DEPARTURE.plusDays(1), null, null);
    }

    private void g531() {
        String shape = "shape-745";
        trip(G531, "G531", "S98", shape, DAY, "VNP", 1, "06:08", "NKH", 10, "10:42");
        stubGeometry(G531, DAY, shape, "VNP", "NKH", 1, 10);
    }

    private void stubGeometry(String trip, LocalDate day, String shape, String from, String to, int board, int alight) {
        boolean ready = shape != null;
        when(geometry.segment(VERSION, trip, day.toString(), from, to, Integer.toString(board),
                Integer.toString(alight))).thenReturn(new MvpDtos.SegmentGeometry(VERSION, day.toString(), trip,
                        shape, from, to, board, alight, "WGS84", ready ? "READY" : "UNAVAILABLE",
                        ready ? null : "NO_SHAPE", List.of(), "APPROXIMATE", null, null, null, "fixed fixture", "GTFS"));
    }

    private void trip(String id, String name, String service, String shape, LocalDate day, String from,
                      int board, String departure, String to, int alight, String arrival) {
        var run = new ServiceDay();
        run.serviceId = service;
        run.serviceDate = day;
        calendar.add(run);
        stops.add(stop(id, name, service, shape, from, board, departure));
        stops.add(stop(id, name, service, shape, to, alight, arrival));
    }

    private static ScheduledStop stop(String id, String name, String service, String shape, String station,
                                      int sequence, String time) {
        var stop = new ScheduledStop();
        stop.tripId = id;
        stop.tripShortName = name;
        stop.serviceId = service;
        stop.shapeId = shape;
        stop.stopId = station;
        stop.stopSequence = sequence;
        stop.arrivalTime = time + ":00";
        stop.departureTime = stop.arrivalTime;
        stop.arrivalSeconds = LocalTime.parse(time).toSecondOfDay();
        stop.departureSeconds = stop.arrivalSeconds;
        return stop;
    }

    private static CityCatalog.CityDetail city(NodeInput node, String name, CityCatalog.Station... stations) {
        return new CityCatalog.CityDetail(new CityCatalog.City(node.cityId(), name, name, BigDecimal.ZERO,
                BigDecimal.ZERO, "WGS84", stations[0].station().stopId(), stations.length, stations.length),
                List.of(stations));
    }

    private static CityCatalog.Station station(String cityId, String code, String name) {
        return new CityCatalog.Station(cityId, new MvpDtos.Station(code, name, BigDecimal.ZERO, BigDecimal.ZERO,
                "WGS84", 0), "ctamap-v2-2026", code);
    }
}
