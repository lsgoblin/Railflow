package com.railflow.cli;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Structural compatibility check of migration 1 (task 20261118-17).
 *
 * <p>{@code CREATE TABLE IF NOT EXISTS} silently keeps an existing table whose structure differs
 * from the migration. The schema command therefore compares the actual {@code information_schema}
 * columns with the columns migration 1 requires and refuses to register the migration as applied
 * when a required table or column is missing. Unknown tables are never altered or dropped.
 */
public final class SchemaGuard {

    public record TableSpec(String table, Set<String> columns) {
    }

    private static final List<TableSpec> EXPECTED = List.of(
            spec("schema_version", "version", "applied_at"),
            spec("dataset_version", "id", "version_name", "sha256", "source_url", "feed_version", "coverage_start",
                    "coverage_end", "status", "created_at", "activated_at"),
            spec("dataset_active", "singleton_id", "dataset_id"),
            spec("dataset_import_run", "id", "dataset_id", "requested_version", "status", "started_at", "finished_at",
                    "elapsed_ms", "error_code", "report_json"),
            spec("dataset_file", "dataset_id", "file_name", "sha256", "header", "source_rows", "imported_rows",
                    "uncompressed_bytes"),
            spec("gtfs_agency", "dataset_id", "agency_id", "agency_name", "agency_url", "agency_timezone"),
            spec("gtfs_feed_info", "dataset_id", "row_no", "feed_publisher_name", "feed_publisher_url", "feed_lang",
                    "feed_start_date", "feed_end_date", "feed_version"),
            spec("gtfs_stop", "dataset_id", "stop_id", "stop_name", "stop_lat", "stop_lon", "location_type"),
            spec("gtfs_route", "dataset_id", "route_id", "agency_id", "route_short_name", "route_type"),
            spec("gtfs_trip", "dataset_id", "trip_id", "route_id", "service_id", "trip_short_name", "trip_headsign",
                    "shape_id"),
            spec("gtfs_stop_time", "dataset_id", "trip_id", "stop_sequence", "stop_id", "arrival_time",
                    "departure_time", "arrival_seconds", "departure_seconds"),
            spec("gtfs_calendar_date", "dataset_id", "service_id", "service_date", "exception_type"),
            spec("gtfs_shape_point", "dataset_id", "shape_id", "shape_pt_sequence", "shape_pt_lat", "shape_pt_lon"),
            spec("gtfs_translation", "dataset_id", "row_no", "table_name", "field_name", "language", "translation",
                    "record_id")
    );

    private SchemaGuard() {
    }

    private static TableSpec spec(String table, String... columns) {
        return new TableSpec(table, Set.of(columns));
    }

    public static List<TableSpec> expectedTables() {
        return EXPECTED;
    }

    /**
     * @param actual table name to column names as reported by information_schema
     * @return human readable violations; empty when migration 1 structure is satisfied
     */
    public static List<String> check(Map<String, Set<String>> actual) {
        List<String> violations = new ArrayList<>();
        for (TableSpec spec : EXPECTED) {
            Set<String> columns = actual.get(spec.table());
            if (columns == null) {
                violations.add("缺少表 " + spec.table());
                continue;
            }
            List<String> missing = new ArrayList<>();
            for (String required : spec.columns()) {
                if (!columns.contains(required)) {
                    missing.add(required);
                }
            }
            if (!missing.isEmpty()) {
                missing.sort(String::compareTo);
                violations.add("表 " + spec.table() + " 缺少列 " + String.join(",", missing));
            }
        }
        return violations;
    }

    /** Convenience for tests: builds the actual map from a table -> column list structure. */
    public static Map<String, Set<String>> mapOf(String table, String... columns) {
        Map<String, Set<String>> map = new LinkedHashMap<>();
        map.put(table, Set.of(columns));
        return map;
    }
}
