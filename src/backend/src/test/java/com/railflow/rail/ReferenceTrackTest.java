package com.railflow.rail;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.railflow.rail.dto.MvpDtos;
import com.railflow.rail.mapper.TripMapper;
import com.railflow.rail.mapper.TripMapper.TripEndpoints;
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
        candidate("other","D8345",false,22,21);
        var source = candidate("4962","D8341",false,22,21);
        var result = match();
        assertEquals("L3",result.matchLevel());
        assertNull(result.reason());
        assertEquals(22,result.geometry().points().get(0)[1]);
        assertEquals(live,result.stops());
        assertSame(source,result.geometry());
        Collections.reverse(pairs);
        assertSame(source,match().geometry());
    }

    @Test void longerRouteIsClippedBeforeComparison() {
        var line = candidate("4961","D8343",true,22,21);
        var result = match();
        assertEquals("L4",result.matchLevel());
        assertSame(line,result.geometry());
        verify(geometry).clipTrip(eq(1L),eq("v"),eq("4961"),any(),any(),eq(0),eq(1),isNull());
    }

    @Test void noToleranceNoMajorityNoDowngrade() {
        when(trips.findTrainEndpoints(1,"D8335")).thenReturn(List.of(new TripEndpoints("old","甲","乙")));
        candidate("A","D1",false,22,21);
        candidate("B","D2",false,22,21);
        candidate("C","D3",false,Math.nextUp(22.0),21);
        candidate("D","D4",true,22,21);
        var result = match();
        assertEquals("L3",result.matchLevel());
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
        candidate("long","D3",true,22,21);
        var result = match();
        assertEquals("L3",result.matchLevel());
        assertEquals("UNVERIFIED_GEOMETRY",result.reason());
        assertNull(result.geometry());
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

    @Test void everyNamesakeMustHaveKnownDifferentEndpoints() {
        candidate("other","D1",false,22,21);
        var unrelated = new TripEndpoints("other-route","甲","乙");
        for (var blocking : List.of(new TripEndpoints("same","南宁东","防城港北"),
                new TripEndpoints("unknown",null,"乙"), new TripEndpoints("blank","甲"," "))) {
            when(trips.findTrainEndpoints(1,"D8335")).thenReturn(List.of(unrelated,blocking));
            var result = match();
            assertEquals("L2",result.matchLevel());
            assertEquals("ROUTE_CONFLICT",result.reason());
            assertNull(result.geometry());
            assertEquals(live,result.stops());
        }
        verifyNoInteractions(geometry);
    }

    @Test void oneChangedEndpointOrReversedEndpointsAllowClippedReference() {
        when(trips.findTrainEndpoints(1,"D8335")).thenReturn(List.of(
                new TripEndpoints("origin","甲","防城港北"),new TripEndpoints("destination","南宁东","乙"),
                new TripEndpoints("reverse","防城港北","南宁东")));
        var line = candidate("long","D8343",true,22,21);
        var result = match();
        assertEquals("L4",result.matchLevel());
        assertSame(line,result.geometry());
    }

    @Test void sameCodeWithDirectedPairCannotBypassFullRouteConflict() {
        candidate("known","D8335",true,22,21);
        candidate("other","D1",false,22,21);
        var result = match();
        assertEquals("L2",result.matchLevel());
        assertEquals("ROUTE_CONFLICT",result.reason());
        verify(trips,never()).findTrainEndpoints(anyLong(),anyString());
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
        all.add(new LiveTrack.Stop("东兴市","20:58","----"));
        when(trips.findTrainEndpoints(1,"D8335")).thenReturn(List.of(new TripEndpoints("same","南宁","东兴市")));
        var conflict = service.match(1,"v",train,all,1,2,null);
        assertEquals("L2",conflict.matchLevel());
        assertEquals("ROUTE_CONFLICT",conflict.reason());
        verifyNoInteractions(geometry);
        when(trips.findTrainEndpoints(1,"D8335")).thenReturn(List.of(new TripEndpoints("other","南宁东","防城港北")));
        var result = service.match(1,"v",train,all,1,2,null);
        assertEquals("L4",result.matchLevel());
        assertEquals(live,result.stops());
    }

    @Test void invalidCoordinatesBlockReference() {
        candidate("A","D1",false,22,Double.NaN);
        assertEquals("UNVERIFIED_GEOMETRY",match().reason());
    }

    @Test void simulatedFiveStopG5204CanUseAnotherTrainDespiteDifferentTimes() {
        var current = new LiveDirect.Train("G5204","58000G520400","XMS","FZS","厦门","福州",
                OffsetDateTime.parse("2026-12-28T06:29+08:00"),OffsetDateTime.parse("2026-12-28T08:15+08:00"),
                true,List.of(),null,null,null);
        var stops = List.of(new LiveTrack.Stop("厦门","----","06:29"),new LiveTrack.Stop("厦门北","06:51","06:53"),
                new LiveTrack.Stop("泉州东","07:18","07:19"),new LiveTrack.Stop("福州南","07:57","08:00"),
                new LiveTrack.Stop("福州","08:15","----"));
        when(trips.findTrainEndpoints(1,"G5204")).thenReturn(List.of(new TripEndpoints("6u000G520405","湛江北","广州")));
        var pair = new TripPairRow();
        pair.tripId="58000G51040A"; pair.tripShortName="G5104"; pair.boardSequence=1; pair.alightSequence=5;
        when(trips.findSegmentPairs(1,"XMS","FZS")).thenReturn(List.of(pair));
        var local = List.of(stop(1,"XMS","厦门"),stop(2,"B","厦门北"),stop(3,"C","泉州东"),
                stop(4,"D","福州南"),stop(5,"FZS","福州"));
        local.get(0).departureTime="08:30:00"; local.get(2).departureTime="09:20:00";
        local.get(3).arrivalTime="09:58:00"; local.get(4).arrivalTime="10:30:00";
        when(trips.findStopTimes(1,pair.tripId)).thenReturn(local);
        var trip = new TripRow(); trip.tripId=pair.tripId; trip.shapeId="shape-2057";
        when(trips.findTrip(1,pair.tripId)).thenReturn(trip);
        var line = mock(MvpDtos.SegmentGeometry.class);
        when(line.status()).thenReturn("READY");
        when(line.points()).thenReturn(List.of(new double[]{118,24},new double[]{119,26}));
        when(geometry.clipTrip(1,"v",pair.tripId,trip,local,0,4,null)).thenReturn(line);
        var result = service.match(1,"v",current,stops,0,4,null);
        assertEquals("L3",result.matchLevel());
        assertSame(line,result.geometry());
        assertEquals(stops,result.stops());
        assertNull(result.reason());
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
