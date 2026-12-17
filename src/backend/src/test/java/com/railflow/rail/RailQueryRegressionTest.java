package com.railflow.rail;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.railflow.rail.mapper.DatasetMapper;
import com.railflow.rail.mapper.StationMapper;
import com.railflow.rail.mapper.TimetableMapper.ServiceDay;
import com.railflow.rail.mapper.TripMapper;
import com.railflow.rail.model.DatasetRow;
import com.railflow.rail.model.ImportRunRow;
import com.railflow.rail.model.TripPairRow;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class RailQueryRegressionTest {
    private final DatasetResolver resolver = mock(DatasetResolver.class);
    private final DatasetRow dataset = new DatasetRow();

    RailQueryRegressionTest() {
        dataset.id = 1;
        dataset.versionName = "v";
        dataset.coverageStart = LocalDate.of(2026, 11, 16);
        dataset.coverageEnd = dataset.coverageStart.plusDays(1);
        when(resolver.resolve("v")).thenReturn(new DatasetResolver.Resolved(dataset, List.of()));
    }

    @Test
    void historyKeepsCountsAndWarningsIndependentAcrossMissingAndMalformedReports() {
        var mapper = mock(DatasetMapper.class);
        var service = new ImportHistoryService(resolver, mapper, new ObjectMapper());
        var historical = new ImportRunRow();
        historical.reportJson = """
                {"files":[{"fileName":"a","sourceRows":5,"importedRows":4}]}
                """;
        var invalid = new ImportRunRow();
        invalid.reportJson = "{";
        var current = new ImportRunRow();
        current.reportJson = """
                {"files":{},"warnings":["a","b"],"private":"hidden"}
                """;
        when(mapper.findRuns(1, 50, 0)).thenReturn(List.of(historical, invalid, current, new ImportRunRow()));
        var items = service.page("v", null, null).items();
        assertEquals(Map.of("a", Map.of("sourceRows", 5L, "importedRows", 4L)), items.get(0).fileCounts());
        assertTrue(items.get(0).warnings().isEmpty());
        assertEquals(List.of("a", "b"), items.get(2).warnings());
        for (int index : List.of(1, 2, 3)) {
            assertTrue(items.get(index).fileCounts().isEmpty());
        }
        assertTrue(items.get(1).warnings().isEmpty());
        assertTrue(items.get(3).warnings().isEmpty());
    }

    @Test
    void directPairsDistinguishNoRouteFromNoServiceAndKeepBothDayOffsets() {
        var trips = mock(TripMapper.class);
        var stations = mock(StationMapper.class);
        when(stations.countById(eq(1L), anyString())).thenReturn(1L);
        var service = new TripService(resolver, trips, stations);
        var day = new ServiceDay();
        day.serviceId = "s";
        day.serviceDate = dataset.coverageStart;
        var calendar = new CalendarModel(dataset, List.of(day), List.of());
        when(resolver.calendar(dataset)).thenReturn(calendar);
        assertEquals("NO_DIRECT_TRIP", service.search("v", "a", "b", "2026-11-16").emptyReason());
        var pair = new TripPairRow();
        pair.serviceId = "s";
        pair.tripId = "t";
        pair.boardDepartureSeconds = 90000;
        pair.alightArrivalSeconds = 180000;
        when(trips.findSegmentPairs(1, "a", "b")).thenReturn(List.of(pair));
        assertEquals("NO_SERVICE_ON_DATE", service.search("v", "a", "b", "2026-11-17").emptyReason());
        assertEquals("NO_SIMULATION", service.search("v", "a", "b", "2026-11-18").emptyReason());
        var result = service.search("v", "a", "b", "2026-11-16");
        assertNull(result.emptyReason());
        var trip = result.items().get(0);
        assertEquals(1, trip.from().departureDayOffset());
        assertEquals(2, trip.to().arrivalDayOffset());
        assertEquals("2026-11-18T02:00:00+08:00", trip.to().arrivalDateTime());
    }
}
