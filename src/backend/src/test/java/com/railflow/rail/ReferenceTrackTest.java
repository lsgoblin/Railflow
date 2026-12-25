package com.railflow.rail;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.railflow.rail.dto.MvpDtos;
import com.railflow.rail.mapper.TripMapper;
import com.railflow.rail.model.*;
import java.time.OffsetDateTime;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ReferenceTrackTest {
    private final TripMapper trips = mock(TripMapper.class);
    private final GeometryService geometry = mock(GeometryService.class);
    private final LiveRail api = mock(LiveRail.class);
    private final DatasetResolver datasets = mock(DatasetResolver.class);
    private final CityCatalog catalog = mock(CityCatalog.class);
    private final LiveTrack service = new LiveTrack(new LiveDirect(api,datasets,catalog), trips, geometry);
    private final LiveDirect.Train train = new LiveDirect.Train("D8335","71000D833519","NFZ","FBZ","南宁东","防城港北",
            OffsetDateTime.parse("2026-12-25T19:35+08:00"),OffsetDateTime.parse("2026-12-25T20:26+08:00"),true,List.of(),null,null,null);
    private final List<TripPairRow> pairs = new ArrayList<>();
    private final List<LiveTrack.Stop> live = List.of(new LiveTrack.Stop("南宁东","----","19:35"),
            new LiveTrack.Stop("防城港北","20:26","----"));

    private LiveTrack.Detail match() {
        when(trips.findSegmentPairs(1,"NFZ","FBZ")).thenReturn(pairs);
        return service.match(1,"v",train,live,0,1,null);
    }

    private MvpDtos.SegmentGeometry candidate(String id, String code, boolean longer, double... latitudes) {
        var pair = new TripPairRow();
        pair.tripId = id;
        pair.tripShortName = code;
        pair.shapeId = "shape-" + id;
        pair.boardSequence = 1;
        pair.alightSequence = 2;
        pair.boardStopId = "NFZ";
        pair.alightStopId = "FBZ";
        pairs.add(pair);
        var trip = new TripRow();
        trip.tripId = id;
        trip.tripShortName = code;
        trip.shapeId = pair.shapeId;
        var stops = new ArrayList<>(List.of(stop(1,"NFZ","南宁东"),stop(2,"FBZ","防城港北")));
        if (longer) stops.add(stop(3,"DXZ","东兴市"));
        when(trips.findTrip(1,id)).thenReturn(trip);
        when(trips.findStopTimes(1,id)).thenReturn(stops);
        var points = Arrays.stream(latitudes).mapToObj(lat -> new double[]{108,lat}).toList();
        var line = new MvpDtos.SegmentGeometry("v",null,id,trip.shapeId,"NFZ","FBZ",1,2,"WGS84",
                points.isEmpty()?"UNAVAILABLE":"READY",points.isEmpty()?"NO_SHAPE":null,points,
                "APPROXIMATE","test",null,null,"fixture","GTFS");
        when(geometry.clipTrip(1,"v",id,trip,stops,0,1,null)).thenReturn(line);
        return line;
    }

    private static StopTimeRow stop(int n,String id,String name) {
        var s = new StopTimeRow();
        s.stopId=id; s.stopName=name; s.stopSequence=n;
        return s;
    }

    @Test void exactCoordinatesAcrossDifferentShapesAndFullRoutePriority() {
        candidate("long","D8343",true,23,21);
        candidate("4962","D8341",false,22,21);
        candidate("other","D8345",false,22,21);
        var result = match();
        assertEquals("L3",result.matchLevel());
        assertNull(result.reason());
        assertEquals(22,result.geometry().points().get(0)[1]);
        assertEquals(live,result.stops());
    }

    @Test void longerRouteIsClippedBeforeComparison() {
        var line = candidate("4961","D8343",true,22,21);
        var result = match();
        assertEquals("L4",result.matchLevel());
        assertSame(line,result.geometry());
        verify(geometry).clipTrip(eq(1L),eq("v"),eq("4961"),any(),any(),eq(0),eq(1),isNull());
    }

    @Test void noToleranceNoMajorityNoDowngrade() {
        candidate("A","D1",false,22,21);
        candidate("B","D2",false,22,21);
        candidate("C","D3",false,Math.nextUp(22.0),21);
        candidate("D","D4",true,22,21);
        var result = match();
        assertEquals("AMBIGUOUS_GEOMETRY",result.reason());
        assertNull(result.geometry());
    }

    @Test void differentSamplingOrOrderIsNotEquivalent() {
        candidate("A","D1",true,22,21);
        candidate("B","D2",true,22,21.5,21);
        assertEquals("AMBIGUOUS_GEOMETRY",match().reason());
        pairs.remove(1);
        candidate("C","D3",true,21,22);
        assertEquals("AMBIGUOUS_GEOMETRY",match().reason());
    }

    @Test void missingGeometryCannotSilentlyRemoveACompetitor() {
        candidate("A","D1",false,22,21);
        candidate("B","D2",false);
        assertNull(match().geometry());
    }

    @Test void knownNumberConflictNeverBorrowsAnotherTrip() {
        candidate(train.trainNo(),"D8335",true,22,21);
        candidate("other","D1",false,22,21);
        var result = match();
        assertEquals("L1",result.matchLevel());
        assertNull(result.geometry());
        verifyNoInteractions(geometry);
    }

    @Test void namesakeWithoutGeometryDoesNotFallBack() {
        candidate("other","D1",false,22,21);
        candidate("known","D8335",false);
        var result = match();
        assertEquals("L2",result.matchLevel());
        assertEquals("NO_SHAPE",result.reason());
    }

    @Test void sameCodeElsewhereBlocksCrossTrainReuse() {
        candidate("other","D1",false,22,21);
        when(trips.hasTrainCode(1,"D8335")).thenReturn(true);
        assertEquals("ROUTE_CONFLICT",match().reason());
        verifyNoInteractions(geometry);
    }

    @Test void knownCodeRequiresOneVerifiedFullRoute() {
        var line = candidate("A","D8335",false,22,21);
        assertSame(line,match().geometry());
        candidate("B","D8335",false,22,21);
        assertEquals("AMBIGUOUS_TRIP",match().reason());
    }

    @Test void missingIntermediateStopAndReverseDirectionAreExcluded() {
        candidate("A","D1",false,22,21);
        when(trips.findStopTimes(1,"A")).thenReturn(List.of(stop(1,"NFZ","南宁东"),stop(2,"Q","钦州东"),stop(3,"FBZ","防城港北")));
        candidate("B","D2",false,21,22);
        when(trips.findStopTimes(1,"B")).thenReturn(List.of(stop(1,"FBZ","防城港北"),stop(2,"NFZ","南宁东")));
        assertEquals("NO_REFERENCE_ROUTE",match().reason());
        verifyNoInteractions(geometry);
    }

    @Test void segmentIsNotMistakenForDynamicFullRoute() {
        candidate("A","D1",false,22,21);
        when(trips.findSegmentPairs(1,"NFZ","FBZ")).thenReturn(pairs);
        var all = new ArrayList<>(live);
        all.add(0,new LiveTrack.Stop("南宁","----","19:10"));
        var result = service.match(1,"v",train,all,1,2,null);
        assertEquals("L4",result.matchLevel());
        assertEquals(live,result.stops());
    }

    @Test void invalidCoordinatesBlockReference() {
        candidate("A","D1",false,22,Double.NaN);
        assertEquals("UNVERIFIED_GEOMETRY",match().reason());
    }

    @Test void upstreamFailureAndBoundaryMismatchStayAtStops() throws Exception {
        var row = new DatasetRow(); row.id=1L; row.versionName="v";
        when(datasets.resolveActive()).thenReturn(new DatasetResolver.Resolved(row,List.of()));
        var snapshot = mock(CityCatalog.Snapshot.class);
        when(catalog.load(row)).thenReturn(snapshot);
        var from = new MvpDtos.Station("NFZ","南宁东",null,null,"WGS84",0);
        var to = new MvpDtos.Station("FBZ","防城港北",null,null,"WGS84",0);
        when(snapshot.stations()).thenReturn(Map.of("NFZ",new CityCatalog.Station("a",from,"test",null),
                "FBZ",new CityCatalog.Station("b",to,"test",null)));
        var data = new ObjectMapper().readTree("""
                {"train_no":"71000D833519","date":"2026-12-25","stops":[
                {"station_no":1,"station_name":"南宁东","is_enabled":true,"start_time":"19:36"},
                {"station_no":2,"station_name":"防城港北","is_enabled":true,"arrive_time":"20:26"}]}
                """);
        when(api.get(eq("stops"),anyMap())).thenThrow(new LiveRail.Failure("FORMAT"))
                .thenReturn(new LiveRail.Reply(data,null));
        assertEquals("FORMAT",service.track(train).reason());
        assertEquals("BOUNDARY_MISMATCH",service.track(train).reason());
        verifyNoInteractions(trips,geometry);
    }
}
