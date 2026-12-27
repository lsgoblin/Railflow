package com.railflow.rail;

import com.railflow.rail.dto.MvpDtos;
import com.railflow.rail.mapper.TripMapper;
import com.railflow.rail.model.StopTimeRow;
import com.railflow.rail.model.TripPairRow;
import com.railflow.rail.model.TripRow;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;
import static com.railflow.rail.LiveDirect.*;

@RestController
@Profile("web")
class LiveTrack {
    private final LiveDirect direct;
    private final TripMapper trips;
    private final GeometryService geometry;

    LiveTrack(LiveDirect direct, TripMapper trips, GeometryService geometry) {
        this.direct = direct;
        this.trips = trips;
        this.geometry = geometry;
    }

    record Stop(String name, String arrival, String departure) {}
    record Detail(List<Stop> stops, LiveRail.Stamp source, MvpDtos.SegmentGeometry geometry, String reason,
                  String matchLevel) {}
    private record Candidate(String tripId, List<StopTimeRow> local, int from, int to) {}

    @PostMapping("/api/live/track")
    Detail track(@RequestBody Train train) {
        check(train.departureAt()!=null && train.arrivalAt()!=null && train.trainNo()!=null
                && train.arrivalAt().isAfter(train.departureAt())
                && train.trainNo().matches("[a-zA-Z0-9]{1,32}") && train.trainCode()!=null && !train.trainCode().isBlank()
                && train.trainCode().equals(train.trainCode().strip()));
        var dataset = direct.datasets.resolveActive().row();
        var directory = direct.catalog.load(dataset);
        check(train.fromCode()!=null && train.toCode()!=null && directory.stations().containsKey(train.fromCode())
                && directory.stations().containsKey(train.toCode())
                && directory.stations().get(train.fromCode()).station().stopName().equals(train.from())
                && directory.stations().get(train.toCode()).station().stopName().equals(train.to()));
        var day = train.departureAt().atZoneSameInstant(LiveRail.ZONE).toLocalDate();
        List<Stop> stops = new ArrayList<>();
        LiveRail.Stamp source = null;
        try {
            var reply = direct.api.get("stops",Map.of("date",day.toString(),"train_no",train.trainNo(),
                    "from",train.fromCode(),"to",train.toCode()));
            source = reply.stamp();
            if (!train.trainNo().equals(str(reply.data(),"train_no")) || !day.toString().equals(str(reply.data(),"date")))
                return new Detail(stops,source,null,"INSTANCE_MISMATCH","STOPS");
            boolean ordered = true;
            for (var row : reply.rows("stops")) {
                if (!row.path("station_no").asText().matches("0*" + (stops.size()+1))
                        || !row.path("station_name").isTextual() || str(row,"station_name").isBlank())
                    ordered = false;
                stops.add(new Stop(str(row,"station_name"),str(row,"arrive_time"),str(row,"start_time")));
            }
            if (!ordered) return new Detail(stops,source,null,"UNVERIFIED_ORDER","STOPS");
            var names = stops.stream().map(Stop::name).toList();
            int a = names.indexOf(train.from()), b = names.indexOf(train.to());
            if (a<0 || b<=a || new HashSet<>(names).size()!=names.size()
                    || !train.departureAt().atZoneSameInstant(LiveRail.ZONE).toLocalTime().toString().equals(stops.get(a).departure)
                    || !train.arrivalAt().atZoneSameInstant(LiveRail.ZONE).toLocalTime().toString().equals(stops.get(b).arrival))
                return new Detail(stops,source,null,"BOUNDARY_MISMATCH","STOPS");
            var segment = stops.subList(a,b+1);
            for (int i=a;i<=b;i++) {
                if (!reply.rows("stops").get(i).path("is_enabled").asBoolean(false))
                    return new Detail(segment,source,null,"UNVERIFIED_ORDER","STOPS");
            }
            return match(dataset.id,dataset.versionName,train,stops,a,b,source);
        } catch (LiveRail.Failure e) {
            return new Detail(stops,source,null,e.getMessage(),"STOPS");
        }
    }

    Detail match(long datasetId, String version, Train train, List<Stop> stops, int a, int b, LiveRail.Stamp source) {
        var segment = stops.subList(a,b+1);
        var names = stops.stream().map(Stop::name).toList();
        // A known train can change public code en route. Never bypass a conflicting identity.
        var exact = trips.findTrip(datasetId,train.trainNo());
        if (exact!=null) {
            var line = verifiedTrip(datasetId,version,train,exact,names,a,b);
            return new Detail(segment,source,line,line==null ? "ROUTE_CONFLICT" : line.reason(),"L1");
        }
        var pairs = trips.findSegmentPairs(datasetId,train.fromCode(),train.toCode());
        var sameCode = pairs.stream().filter(p -> train.trainCode().equals(
                TripService.trainName(p.tripShortName,p.routeShortName,p.tripId))).toList();
        if (sameCode.isEmpty()) {
            // L2.5 compares the full stops response, not the passenger's segment.
            for (var route : trips.findTrainEndpoints(datasetId,train.trainCode())) {
                if (route.origin()==null || route.origin().isBlank()
                        || route.destination()==null || route.destination().isBlank()
                        || (route.origin().equals(names.get(0)) && route.destination().equals(names.get(names.size()-1))))
                    return new Detail(segment,source,null,"ROUTE_CONFLICT","L2");
            }
        }

        List<Candidate> full = new ArrayList<>(), sections = new ArrayList<>();
        for (var pair : sameCode.isEmpty() ? pairs : sameCode) {
            var local = trips.findStopTimes(datasetId,pair.tripId);
            var localNames = local.stream().map(s -> s.stopName).toList();
            int from = localNames.indexOf(train.from()), to = localNames.indexOf(train.to());
            if (from<0 || to<=from || to-from!=b-a || !boundaries(pair,local,train,from,to)
                    || !localNames.subList(from,to+1).equals(names.subList(a,b+1))) continue;
            if (new HashSet<>(localNames).size()!=localNames.size()) continue;
            var candidate = new Candidate(pair.tripId,local,from,to);
            if (localNames.equals(names)) full.add(candidate);
            else sections.add(candidate);
        }
        if (!sameCode.isEmpty()) {
            if (full.size()!=1)
                return new Detail(segment,source,null,full.isEmpty() ? "ROUTE_CONFLICT" : "AMBIGUOUS_TRIP","L2");
            var line = clip(datasetId,version,full.get(0));
            return new Detail(segment,source,line,line==null ? "ROUTE_CONFLICT" : line.reason(),"L2");
        }
        String level = full.isEmpty() ? "L4" : "L3";
        MvpDtos.SegmentGeometry reference = null;
        // Compare the ordered clipped coordinates, not trip IDs, shape IDs or point counts.
        for (var candidate : full.isEmpty() ? sections : full) {
            var line = clip(datasetId,version,candidate);
            if (!usable(line)) return new Detail(segment,source,null,"UNVERIFIED_GEOMETRY",level);
            if (reference!=null && !sameDirection(reference.points(),line.points()))
                return new Detail(segment,source,null,"AMBIGUOUS_GEOMETRY",level);
            // The shared pair query orders by timetable. Give identical geometry a stable source instead.
            if (reference==null || line.tripId().compareTo(reference.tripId())<0) reference=line;
        }
        return new Detail(segment,source,reference,reference==null ? "NO_REFERENCE_ROUTE" : null,level);
    }

    private static boolean boundaries(TripPairRow pair, List<StopTimeRow> local, Train train, int from, int to) {
        return train.fromCode().equals(local.get(from).stopId) && train.toCode().equals(local.get(to).stopId)
                && pair.boardSequence==local.get(from).stopSequence && pair.alightSequence==local.get(to).stopSequence
                && pair.boardSequence<pair.alightSequence;
    }

    private MvpDtos.SegmentGeometry clip(long datasetId, String version, Candidate candidate) {
        var trip = trips.findTrip(datasetId,candidate.tripId);
        if (trip==null) return null;
        return geometry.clipTrip(datasetId,version,candidate.tripId,trip,candidate.local,candidate.from,candidate.to,null);
    }

    static boolean sameDirection(List<double[]> first, List<double[]> second) {
        return Arrays.deepEquals(first.toArray(),second.toArray());
    }

    private static boolean usable(MvpDtos.SegmentGeometry line) {
        if (line==null || !"READY".equals(line.status()) || line.points()==null || line.points().size()<2) return false;
        for (double[] p : line.points()) {
            if (p==null || p.length!=2 || !Double.isFinite(p[0]) || !Double.isFinite(p[1])
                    || Math.abs(p[0])>180 || Math.abs(p[1])>90) return false;
        }
        return !Arrays.equals(line.points().get(0),line.points().get(line.points().size()-1));
    }

    MvpDtos.SegmentGeometry verifiedTrip(long datasetId, String version, Train train, TripRow trip,
                                         List<String> names, int a, int b) {
        if (!train.trainNo().equals(trip.tripId)) return null;
        List<StopTimeRow> local = trips.findStopTimes(datasetId,trip.tripId);
        if (!sameRoute(names,local.stream().map(s -> s.stopName).toList(),a,b)
                || !train.fromCode().equals(local.get(a).stopId)
                || !train.toCode().equals(local.get(b).stopId)
                || local.get(a).stopSequence >= local.get(b).stopSequence) return null;
        return geometry.clipTrip(datasetId,version,trip.tripId,trip,local,a,b,null);
    }

    static boolean sameRoute(List<String> live, List<String> local, int a, int b) {
        return a>=0 && b>a && b<live.size() && live.equals(local) && !live.contains("")
                && new HashSet<>(live).size()==live.size();
    }
}
