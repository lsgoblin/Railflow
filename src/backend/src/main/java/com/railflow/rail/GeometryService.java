package com.railflow.rail;

import com.railflow.common.ApiException;
import com.railflow.common.ErrorCode;
import com.railflow.common.Params;
import com.railflow.geometry.SegmentGeometryCalculator;
import com.railflow.geometry.StationProxies;
import com.railflow.geometry.LocalRail;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.railflow.geometry.SegmentGeometryCalculator.Point;
import com.railflow.rail.dto.MvpDtos;
import com.railflow.rail.mapper.TripMapper;
import com.railflow.rail.model.ShapePointRow;
import com.railflow.rail.model.StopTimeRow;
import com.railflow.rail.model.TripRow;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Service;

/**
 * Segment geometry for the consumed board/alight interval (docs/design/mvp-contract.md §7).
 *
 * <p>Unavailability is a 200 response with {@code status=UNAVAILABLE} and a reason; it never
 * removes the textual trip result and is never reported as an HTTP failure.
 */
@Service
public class GeometryService {

    private final DatasetResolver datasetResolver;
    private final TripMapper tripMapper;
    private final TripService tripService;

    private final ObjectMapper json;

    public GeometryService(DatasetResolver datasetResolver, TripMapper tripMapper, TripService tripService,
                           ObjectMapper json) {
        this.json = json;
        this.datasetResolver = datasetResolver;
        this.tripMapper = tripMapper;
        this.tripService = tripService;
    }

    public MvpDtos.SegmentGeometry segment(String datasetVersion, String tripIdRaw, String referenceServiceDateRaw,
                                           String fromStopIdRaw, String toStopIdRaw, String boardSequenceRaw,
                                           String alightSequenceRaw) {
        // Format validation before any version lookup or database access (task 20261118-19).
        String version = Params.requireText(datasetVersion, "datasetVersion", 64);
        String tripId = Params.requireText(tripIdRaw, "tripId", 128);
        String fromStopId = Params.requireText(fromStopIdRaw, "fromStopId", 128);
        String toStopId = Params.requireText(toStopIdRaw, "toStopId", 128);
        int boardSequence = Params.requiredPositiveInt(boardSequenceRaw, "boardSequence");
        int alightSequence = Params.requiredPositiveInt(alightSequenceRaw, "alightSequence");
        LocalDate referenceDate = Params.requireIsoDate(referenceServiceDateRaw, "referenceServiceDate");
        DatasetResolver.Resolved resolved = datasetResolver.resolve(version);
        datasetResolver.requireCoverage(resolved.row(), referenceDate);

        long datasetId = resolved.row().id;
        TripRow trip = tripMapper.findTrip(datasetId, tripId);
        if (trip == null) {
            throw new ApiException(ErrorCode.TRIP_NOT_FOUND);
        }
        tripService.requireServiceRuns(resolved.row(), trip, referenceDate);

        List<StopTimeRow> stops = tripMapper.findStopTimes(datasetId, tripId);
        int boardIndex = indexOfSequence(stops, boardSequence);
        int alightIndex = indexOfSequence(stops, alightSequence);
        if (boardIndex < 0 || alightIndex < 0 || boardSequence >= alightSequence) {
            throw new ApiException(ErrorCode.SEGMENT_ORDER_INVALID);
        }
        if (!stops.get(boardIndex).stopId.equals(fromStopId) || !stops.get(alightIndex).stopId.equals(toStopId)) {
            throw new ApiException(ErrorCode.SEGMENT_ORDER_INVALID);
        }

        return clipTrip(datasetId, version, tripId, trip, stops, boardIndex, alightIndex, referenceDate.toString());
    }

    MvpDtos.SegmentGeometry clipTrip(long datasetId, String version, String tripId, TripRow trip,
                                      List<StopTimeRow> stops, int boardIndex, int alightIndex, String date) {
        String fromStopId = stops.get(boardIndex).stopId, toStopId = stops.get(alightIndex).stopId;
        int boardSequence = stops.get(boardIndex).stopSequence, alightSequence = stops.get(alightIndex).stopSequence;
        List<ShapePointRow> rows = trip.shapeId == null || trip.shapeId.isBlank()
                ? List.of() : tripMapper.findShapePoints(datasetId, trip.shapeId);
        TripMapper.Supplement supplement = rows.isEmpty() ? tripMapper.findSupplement(datasetId, tripId) : null;
        String type = supplement != null ? supplement.sourceType() : rows.isEmpty() ? null : "GTFS";
        String source = supplement != null ? "rail_geometry_supplement · " + type + " · " + version
                : source(version);
        var result = clip(rows, supplement, stops, boardIndex, alightIndex);
        if (!rows.isEmpty() && ("BOUNDARY_UNRESOLVED".equals(result.reason())
                || "BOUNDARY_AMBIGUOUS".equals(result.reason()))) {
            var line = rows.stream().map(r -> new Point(r.shapePtLat.doubleValue(), r.shapePtLon.doubleValue())).toList();
            var stations = stops.stream().map(r -> new Point(r.stopLat.doubleValue(), r.stopLon.doubleValue())).toList();
            var attempt = StationProxies.retry(version, line, stops.stream().map(r -> r.stopId).toList(),
                    stations, boardIndex, alightIndex, result);
            result = attempt.result();
            if (result.ready()) {
                type = attempt.usesOsm() ? "GTFS_OSM_PROXY" : "GTFS_PROXY";
                source += " · 推算站位（未核验）";
                if (attempt.usesOsm()) source += " · © OpenStreetMap contributors (ODbL)";
            } else {
                var timetable = new ArrayList<LocalRail.Stop>(stops.size());
                for (int i = 0; i < stops.size(); i++) {
                    var stop = stops.get(i);
                    timetable.add(new LocalRail.Stop(stop.stopId, stop.stopSequence, stop.arrivalSeconds,
                            stop.departureSeconds, stations.get(i)));
                }
                result = LocalRail.retry(version, tripId, trip.shapeId, line, timetable, boardIndex, alightIndex, result);
                if (result.ready()) {
                    type = "GTFS_OSM_SECTION";
                    source += " · 局部铁路补段（推算未核验） · © OpenStreetMap contributors (ODbL)";
                }
            }
        }
        return new MvpDtos.SegmentGeometry(version, date, tripId, trip.shapeId, fromStopId,
                toStopId, boardSequence, alightSequence, "WGS84", result.status(), result.reason(), result.points(),
                "APPROXIMATE", SegmentGeometryCalculator.METHOD, result.fromDistanceMeters(), result.toDistanceMeters(),
                source, type);
    }

    private SegmentGeometryCalculator.Result clip(List<ShapePointRow> rows, TripMapper.Supplement supplement,
                                                  List<StopTimeRow> stops, int board, int alight) {
        List<Point> shape = new ArrayList<>(rows.size());
        if (rows.isEmpty()) {
            if (supplement == null) {
                return SegmentGeometryCalculator.Result.unavailable("NO_SHAPE");
            }
            if (!readSupplement(supplement, shape)) {
                return SegmentGeometryCalculator.Result.unavailable("INVALID_SHAPE");
            }
        }
        for (ShapePointRow row : rows) {
            if (row.shapePtLat == null || row.shapePtLon == null) {
                return SegmentGeometryCalculator.Result.unavailable("INVALID_SHAPE");
            }
            shape.add(new Point(row.shapePtLat.doubleValue(), row.shapePtLon.doubleValue()));
        }
        List<Double> meters = new ArrayList<>();
        List<Point> stations = new ArrayList<>(stops.size());
        if (supplement != null && supplement.projections() != null) {
            if (!readStations(supplement.projections(), stops, stations, meters)) {
                return SegmentGeometryCalculator.Result.unavailable("BOUNDARY_UNRESOLVED");
            }
        } else {
            for (StopTimeRow stop : stops) {
                if (stop.stopLat == null || stop.stopLon == null) {
                    return SegmentGeometryCalculator.Result.unavailable("INVALID_STATION_COORDINATE");
                }
                stations.add(new Point(stop.stopLat.doubleValue(), stop.stopLon.doubleValue()));
            }
        }
        return new SegmentGeometryCalculator().compute(shape, stations, board, alight, meters);
    }

    // Some supplemental lines were generated against corrected station positions.
    // Bind every position to the timetable before re-running the ordered projection.
    private boolean readStations(String raw, List<StopTimeRow> stops, List<Point> stations, List<Double> meters) {
        try {
            JsonNode positions = json.readTree(raw);
            if (!positions.isArray() || positions.size() != stops.size()) {
                return false;
            }
            for (int i = 0; i < stops.size(); i++) {
                StopTimeRow stop = stops.get(i);
                JsonNode position = positions.get(i);
                if (!stop.tripId.equals(position.path("trip_id").asText())
                        || !stop.stopId.equals(position.path("code").asText())
                        || !Integer.toString(stop.stopSequence).equals(position.path("seq").asText())) {
                    return false;
                }
                meters.add(position.path("s_m").asDouble(Double.NaN));
                stations.add(new Point(position.path("lat").asDouble(Double.NaN),
                        position.path("lon").asDouble(Double.NaN)));
            }
            return true;
        } catch (JsonProcessingException invalid) {
            return false;
        }
    }

    private boolean readSupplement(TripMapper.Supplement row, List<Point> shape) {
        try {
            JsonNode line = json.readTree(row.geometryGeojson());
            JsonNode coordinates = line.path("coordinates");
            if (!"LineString".equals(line.path("type").asText()) || !coordinates.isArray()
                    || coordinates.size() != row.pointCount()) {
                return false;
            }
            for (JsonNode pair : coordinates) {
                if (!pair.isArray() || pair.size() != 2 || !pair.get(0).isNumber() || !pair.get(1).isNumber()) {
                    return false;
                }
                double lon = pair.get(0).doubleValue();
                double lat = pair.get(1).doubleValue();
                if (!Double.isFinite(lon) || !Double.isFinite(lat) || Math.abs(lon) > 180 || Math.abs(lat) > 90) {
                    return false;
                }
                shape.add(new Point(lat, lon));
            }
            return true;
        } catch (JsonProcessingException invalid) {
            return false;
        }
    }
    private static String source(String version) {
        return "GTFS shapes.txt · wensimehrp/chinese-railway-gtfs " + version + " (CC BY 4.0)";
    }

    private static int indexOfSequence(List<StopTimeRow> stops, int sequence) {
        for (int i = 0; i < stops.size(); i++) {
            if (stops.get(i).stopSequence == sequence) {
                return i;
            }
        }
        return -1;
    }

    static boolean isFinite(BigDecimal value) {
        return value != null && Double.isFinite(value.doubleValue());
    }
}
