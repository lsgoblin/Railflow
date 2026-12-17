package com.railflow.rail;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.railflow.rail.mapper.TripMapper;
import com.railflow.rail.model.DatasetRow;
import com.railflow.rail.model.StopTimeRow;
import com.railflow.rail.model.TripRow;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class GeometryServiceTest {
    private static final String LINE = """
            {"type":"LineString","coordinates":[[110,30],[111,30],[112,30]]}
            """;
    private final TripMapper mapper = mock(TripMapper.class);
    private final DatasetResolver resolver = mock(DatasetResolver.class);
    private final GeometryService service = new GeometryService(resolver, mapper, mock(TripService.class),
            new ObjectMapper());
    private final StopTimeRow middle = station(2);

    @BeforeEach
    void setup() {
        DatasetRow dataset = new DatasetRow();
        dataset.id = 42;
        when(resolver.resolve("v")).thenReturn(new DatasetResolver.Resolved(dataset, List.of()));
        TripRow trip = new TripRow();
        trip.tripId = "t";
        when(mapper.findTrip(42, "t")).thenReturn(trip);
        when(mapper.findStopTimes(42, "t")).thenReturn(List.of(station(1), middle, station(3)));
    }

    private static StopTimeRow station(int seq) {
        StopTimeRow row = new StopTimeRow();
        row.stopSequence = seq;
        row.stopId = "s" + seq;
        row.tripId = "t";
        row.stopLat = BigDecimal.valueOf(30);
        row.stopLon = BigDecimal.valueOf(109 + seq);
        return row;
    }

    private com.railflow.rail.dto.MvpDtos.SegmentGeometry segment() {
        return service.segment("v", "t", "2026-11-16", "s2", "s3", "2", "3");
    }

    @ParameterizedTest
    @ValueSource(strings = {"HISTORICAL_MATCH", "HISTORICAL_PROXY", "INFERRED_UNVERIFIED"})
    void clipsSupplementBySequence(String type) {
        when(mapper.findSupplement(42, "t")).thenReturn(new TripMapper.Supplement(type, 3, LINE, null));
        var result = segment();
        assertEquals(type, result.sourceType());
        assertNull(result.shapeId());
        assertEquals("READY", result.status());
        assertEquals(2, result.points().size());
        assertArrayEquals(new double[]{111, 30}, result.points().get(0));
        assertArrayEquals(new double[]{112, 30}, result.points().get(1));
    }

    @Test
    void requiresMatchingStationIdentityBeforeUsingCorrectedCoordinates() {
        middle.stopLat = BigDecimal.valueOf(31);
        String positions = """
                [{"trip_id":"t","seq":"1","code":"s1","lat":"30","lon":"110"},
                 {"trip_id":"t","seq":"2","code":"s2","lat":"30","lon":"111"},
                 {"trip_id":"t","seq":"3","code":"s3","lat":"30","lon":"112"}]
                """;
        when(mapper.findSupplement(42, "t")).thenReturn(
                new TripMapper.Supplement("HISTORICAL_PROXY", 3, LINE, null),
                new TripMapper.Supplement("HISTORICAL_PROXY", 3, LINE, positions),
                new TripMapper.Supplement("HISTORICAL_PROXY", 3, LINE, positions.replace("s2", "wrong")));
        assertEquals("BOUNDARY_UNRESOLVED", segment().reason());
        assertEquals("READY", segment().status());
        assertEquals("BOUNDARY_UNRESOLVED", segment().reason());
    }

    @Test
    void rejectsMissingAndBrokenLines() {
        assertEquals("NO_SHAPE", segment().reason());
        when(mapper.findSupplement(42, "t")).thenReturn(
                new TripMapper.Supplement("HISTORICAL_MATCH", 3, LINE.replace("111", "181"), null),
                new TripMapper.Supplement("HISTORICAL_MATCH", 4, LINE, null));
        assertEquals("INVALID_SHAPE", segment().reason());
        assertEquals("INVALID_SHAPE", segment().reason());
    }
}
