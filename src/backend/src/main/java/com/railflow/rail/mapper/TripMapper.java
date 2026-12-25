package com.railflow.rail.mapper;

import com.railflow.rail.model.ShapePointRow;
import com.railflow.rail.model.StopTimeRow;
import com.railflow.rail.model.TripPairRow;
import com.railflow.rail.model.TripRow;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/** Trip, stop-time, calendar and shape queries inside one dataset version. */
@Mapper
public interface TripMapper {

    record Supplement(String sourceType, int pointCount, String geometryGeojson, String projections) {}

    @Select("SELECT source_type, point_count, geometry_geojson, "
            + "JSON_EXTRACT(provenance, '$.stop_projections') AS projections FROM rail_geometry_supplement "
            + "WHERE dataset_id = #{datasetId} AND trip_id = #{tripId}")
    Supplement findSupplement(@Param("datasetId") long datasetId, @Param("tripId") String tripId);

    @Select("SELECT t.trip_id, t.route_id, t.service_id, t.trip_short_name, t.trip_headsign, t.shape_id, "
            + "r.route_short_name FROM gtfs_trip t "
            + "LEFT JOIN gtfs_route r ON r.dataset_id = t.dataset_id AND r.route_id = t.route_id "
            + "WHERE t.dataset_id = #{datasetId} AND t.trip_id = #{tripId}")
    TripRow findTrip(@Param("datasetId") long datasetId, @Param("tripId") String tripId);

    // Same display-name precedence as TripService.trainName, without restricting the station pair.
    @Select("""
            SELECT EXISTS(SELECT 1 FROM gtfs_trip t
                LEFT JOIN gtfs_route r ON r.dataset_id = t.dataset_id AND r.route_id = t.route_id
                WHERE t.dataset_id = #{datasetId}
                AND COALESCE(NULLIF(TRIM(t.trip_short_name), ''), NULLIF(TRIM(r.route_short_name), ''), t.trip_id)
                    = #{trainCode})
            """)
    boolean hasTrainCode(@Param("datasetId") long datasetId, @Param("trainCode") String trainCode);

    /**
     * Keep pairs independent of the date. The shared calendar distinguishes absence of a
     * direct pair from absence of a scheduled run.
     */
    @Select("SELECT b.trip_id, t.route_id, t.service_id, t.trip_short_name, r.route_short_name, t.shape_id, "
            + "b.stop_sequence AS board_sequence, b.stop_id AS board_stop_id, sb.stop_name AS board_stop_name, "
            + "b.arrival_time AS board_arrival_time, b.departure_time AS board_departure_time, "
            + "b.arrival_seconds AS board_arrival_seconds, b.departure_seconds AS board_departure_seconds, "
            + "a.stop_sequence AS alight_sequence, a.stop_id AS alight_stop_id, sa.stop_name AS alight_stop_name, "
            + "a.arrival_time AS alight_arrival_time, a.departure_time AS alight_departure_time, "
            + "a.arrival_seconds AS alight_arrival_seconds, a.departure_seconds AS alight_departure_seconds "
            + "FROM gtfs_stop_time b "
            + "JOIN gtfs_stop_time a ON a.dataset_id = b.dataset_id AND a.trip_id = b.trip_id "
            + " AND a.stop_id = #{toStopId} AND a.stop_sequence > b.stop_sequence "
            + "JOIN gtfs_trip t ON t.dataset_id = b.dataset_id AND t.trip_id = b.trip_id "
            + "LEFT JOIN gtfs_route r ON r.dataset_id = t.dataset_id AND r.route_id = t.route_id "
            + "JOIN gtfs_stop sb ON sb.dataset_id = b.dataset_id AND sb.stop_id = b.stop_id "
            + "JOIN gtfs_stop sa ON sa.dataset_id = a.dataset_id AND sa.stop_id = a.stop_id "
            + "WHERE b.dataset_id = #{datasetId} AND b.stop_id = #{fromStopId} "
            + "ORDER BY b.departure_seconds ASC, b.trip_id ASC, b.stop_sequence ASC, a.stop_sequence ASC")
    List<TripPairRow> findSegmentPairs(@Param("datasetId") long datasetId, @Param("fromStopId") String fromStopId,
                                       @Param("toStopId") String toStopId);

    @Select("SELECT s.trip_id, s.stop_id, o.stop_name, s.stop_sequence, s.arrival_time, s.departure_time, "
            + "s.arrival_seconds, s.departure_seconds, o.stop_lat, o.stop_lon "
            + "FROM gtfs_stop_time s "
            + "JOIN gtfs_stop o ON o.dataset_id = s.dataset_id AND o.stop_id = s.stop_id "
            + "WHERE s.dataset_id = #{datasetId} AND s.trip_id = #{tripId} ORDER BY s.stop_sequence ASC")
    List<StopTimeRow> findStopTimes(@Param("datasetId") long datasetId, @Param("tripId") String tripId);

    @Select("SELECT shape_pt_sequence, shape_pt_lat, shape_pt_lon FROM gtfs_shape_point "
            + "WHERE dataset_id = #{datasetId} AND shape_id = #{shapeId} ORDER BY shape_pt_sequence ASC")
    List<ShapePointRow> findShapePoints(@Param("datasetId") long datasetId, @Param("shapeId") String shapeId);

}
