package com.railflow.rail;

import com.railflow.rail.dto.MvpDtos;
import com.railflow.rail.mapper.TripMapper;
import com.railflow.rail.model.StopTimeRow;
import com.railflow.rail.model.TripRow;
import java.time.*;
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
    record Detail(List<Stop> stops, LiveRail.Stamp source, MvpDtos.SegmentGeometry geometry, String reason) {}

    @PostMapping("/api/live/track")
    Detail track(@RequestBody Train train) {
        check(train.departureAt()!=null && train.arrivalAt()!=null && train.trainNo()!=null
                && train.trainNo().matches("[a-zA-Z0-9]{1,32}") && train.trainCode()!=null);
        var dataset = direct.datasets.resolveActive().row();
        var directory = direct.catalog.load(dataset);
        check(train.fromCode()!=null && train.toCode()!=null && directory.stations().containsKey(train.fromCode())
                && directory.stations().containsKey(train.toCode()));
        var day = train.departureAt().atZoneSameInstant(LiveRail.ZONE).toLocalDate();
        List<Stop> stops = new ArrayList<>();
        LiveRail.Stamp source = null;
        try {
            var reply = direct.api.get("stops",Map.of("date",day.toString(),"train_no",train.trainNo(),
                    "from",train.fromCode(),"to",train.toCode()));
            source = reply.stamp();
            if (!train.trainNo().equals(str(reply.data(),"train_no")) || !day.toString().equals(str(reply.data(),"date")))
                return new Detail(stops,source,null,"INSTANCE_MISMATCH");
            boolean ordered = true;
            for (var row : reply.rows("stops")) {
                if (row.path("station_no").asInt(-1) != stops.size()+1)
                    ordered = false;
                stops.add(new Stop(str(row,"station_name"),str(row,"arrive_time"),str(row,"start_time")));
            }
            if (!ordered) return new Detail(stops,source,null,"UNVERIFIED_ORDER");
            var names = stops.stream().map(Stop::name).toList();
            int a = names.indexOf(train.from()), b = names.indexOf(train.to());
            if (a<0 || b<=a || new HashSet<>(names).size()!=names.size()
                    || !train.departureAt().atZoneSameInstant(LiveRail.ZONE).toLocalTime().toString().equals(stops.get(a).departure)
                    || !train.arrivalAt().atZoneSameInstant(LiveRail.ZONE).toLocalTime().toString().equals(stops.get(b).arrival))
                return new Detail(stops,source,null,"BOUNDARY_MISMATCH");
            var segment = stops.subList(a,b+1);
            for (int i=a;i<=b;i++) {
                if (!reply.rows("stops").get(i).path("is_enabled").asBoolean(false))
                    return new Detail(segment,source,null,"UNVERIFIED_ORDER");
            }
            // A train can change its public code en route. A known trip must verify
            // its own stops; never substitute a namesake when that verification fails.
            var exact = trips.findTrip(dataset.id,train.trainNo());
            if (exact!=null) {
                var line = verifiedTrip(dataset.id,dataset.versionName,train,exact,names,a,b);
                return new Detail(segment,source,line,line==null ? "NO_VERIFIED_ROUTE" : line.reason());
            }
            var candidates = trips.findSegmentPairs(dataset.id,train.fromCode(),train.toCode()).stream()
                    .filter(p -> train.trainCode().equals(TripService.trainName(p.tripShortName,p.routeShortName,p.tripId)))
                    .toList();
            MvpDtos.SegmentGeometry match = null;
            for (var pair : candidates) {
                var local = trips.findStopTimes(dataset.id,pair.tripId);
                if (!sameRoute(names,local.stream().map(s -> s.stopName).toList(),a,b)
                        || local.get(a).stopSequence!=pair.boardSequence || local.get(b).stopSequence!=pair.alightSequence)
                    continue;
                if (match!=null) return new Detail(segment,source,null,"AMBIGUOUS_TRIP");
                match = geometry.clipTrip(dataset.id,dataset.versionName,pair.tripId,trips.findTrip(dataset.id,pair.tripId),local,a,b,null);
            }
            return new Detail(segment,source,match,match==null ? "NO_VERIFIED_ROUTE" : match.reason());
        } catch (LiveRail.Failure e) {
            return new Detail(stops,source,null,e.getMessage());
        }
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
