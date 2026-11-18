package com.railflow.cli;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Structural compatibility check of migration 1 (tasks 20261118-17 and 25).
 *
 * <p>{@code CREATE TABLE IF NOT EXISTS} silently keeps an existing table whose structure differs
 * from the migration. The schema command therefore compares the actual {@code information_schema}
 * metadata with what migration 1 requires: InnoDB engine, required columns with compatible type,
 * length, nullability and identifier collation, the primary key, the required indexes/unique keys
 * and the status CHECK constraints. Compatible extra columns are allowed; unknown tables are never
 * altered or dropped. A mismatch must fail with {@code SCHEMA_NOT_READY} and must not register the
 * migration as applied.
 */
public final class SchemaGuard {

    public record ColumnSpec(String name, String columnType, boolean nullable, String collation) {
    }

    public record IndexSpec(boolean unique, List<String> columns) {
    }

    public record TableSpec(String table, List<ColumnSpec> columns, List<String> primaryKey,
                            List<IndexSpec> indexes, List<String> checks) {
    }

    public record ColumnInfo(String name, String columnType, boolean nullable, String collation) {
    }

    public record IndexInfo(String name, boolean unique, List<String> columns) {
    }

    public record TableInfo(String table, String engine, Map<String, ColumnInfo> columns,
                            List<IndexInfo> indexes, Set<String> checks) {
    }

    private static final List<TableSpec> EXPECTED = List.of(
            new TableSpec("schema_version",
                    List.of(col("version", "int", false), col("applied_at", "datetime(3)", false)),
                    List.of("version"), List.of(), List.of()),
            new TableSpec("dataset_version",
                    List.of(col("id", "bigint", false), id("version_name", "varchar(64)"),
                            bin("sha256", "char(64)", "ascii_bin"), col("source_url", "text", false),
                            col("feed_version", "varchar(32)", false), col("coverage_start", "date", false),
                            col("coverage_end", "date", false), col("status", "varchar(16)", false),
                            col("created_at", "datetime(3)", false), col("activated_at", "datetime(3)", true)),
                    List.of("id"),
                    List.of(new IndexSpec(true, List.of("version_name"))),
                    List.of("ck_dataset_version_status")),
            new TableSpec("dataset_active",
                    List.of(col("singleton_id", "tinyint", false), col("dataset_id", "bigint", true)),
                    List.of("singleton_id"), List.of(), List.of("ck_dataset_active_singleton")),
            new TableSpec("dataset_import_run",
                    List.of(col("id", "bigint", false), col("dataset_id", "bigint", true),
                            col("requested_version", "varchar(64)", false), col("status", "varchar(16)", false),
                            col("started_at", "datetime(3)", false), col("finished_at", "datetime(3)", true),
                            col("elapsed_ms", "bigint", true), col("error_code", "varchar(64)", true),
                            col("report_json", "json", true)),
                    List.of("id"),
                    List.of(new IndexSpec(false, List.of("dataset_id", "id"))),
                    List.of("ck_import_run_status")),
            new TableSpec("dataset_file",
                    List.of(col("dataset_id", "bigint", false), col("file_name", "varchar(64)", false),
                            bin("sha256", "char(64)", "ascii_bin"), col("header", "text", false),
                            col("source_rows", "bigint", false), col("imported_rows", "bigint", false),
                            col("uncompressed_bytes", "bigint", false)),
                    List.of("dataset_id", "file_name"), List.of(), List.of()),
            new TableSpec("gtfs_agency",
                    List.of(col("dataset_id", "bigint", false), id("agency_id", "varchar(128)"),
                            col("agency_name", "varchar(255)", false), col("agency_url", "text", false),
                            col("agency_timezone", "varchar(64)", false)),
                    List.of("dataset_id", "agency_id"), List.of(), List.of()),
            new TableSpec("gtfs_feed_info",
                    List.of(col("dataset_id", "bigint", false), col("row_no", "int", false),
                            col("feed_publisher_name", "varchar(255)", false),
                            col("feed_publisher_url", "text", false), col("feed_lang", "varchar(32)", false),
                            col("feed_start_date", "date", false), col("feed_end_date", "date", false),
                            col("feed_version", "varchar(32)", false)),
                    List.of("dataset_id", "row_no"), List.of(), List.of()),
            new TableSpec("gtfs_stop",
                    List.of(col("dataset_id", "bigint", false), id("stop_id", "varchar(128)"),
                            col("stop_name", "varchar(255)", false), col("stop_lat", "decimal(10,7)", false),
                            col("stop_lon", "decimal(10,7)", false), col("location_type", "int", false)),
                    List.of("dataset_id", "stop_id"),
                    List.of(new IndexSpec(false, List.of("dataset_id", "stop_name", "stop_id"))), List.of()),
            new TableSpec("gtfs_route",
                    List.of(col("dataset_id", "bigint", false), id("route_id", "varchar(128)"),
                            id("agency_id", "varchar(128)"), col("route_short_name", "varchar(255)", false),
                            col("route_type", "int", false)),
                    List.of("dataset_id", "route_id"),
                    List.of(new IndexSpec(false, List.of("dataset_id", "agency_id"))), List.of()),
            new TableSpec("gtfs_trip",
                    List.of(col("dataset_id", "bigint", false), id("trip_id", "varchar(128)"),
                            id("route_id", "varchar(128)"), id("service_id", "varchar(128)"),
                            col("trip_short_name", "varchar(255)", false),
                            col("trip_headsign", "varchar(255)", false), idNullable("shape_id", "varchar(128)")),
                    List.of("dataset_id", "trip_id"),
                    List.of(new IndexSpec(false, List.of("dataset_id", "service_id", "trip_id")),
                            new IndexSpec(false, List.of("dataset_id", "shape_id"))),
                    List.of()),
            new TableSpec("gtfs_stop_time",
                    List.of(col("dataset_id", "bigint", false), id("trip_id", "varchar(128)"),
                            col("stop_sequence", "int", false), id("stop_id", "varchar(128)"),
                            col("arrival_time", "varchar(16)", false), col("departure_time", "varchar(16)", false),
                            col("arrival_seconds", "int unsigned", false),
                            col("departure_seconds", "int unsigned", false)),
                    List.of("dataset_id", "trip_id", "stop_sequence"),
                    List.of(new IndexSpec(false, List.of("dataset_id", "stop_id", "trip_id", "stop_sequence"))),
                    List.of()),
            new TableSpec("gtfs_calendar_date",
                    List.of(col("dataset_id", "bigint", false), id("service_id", "varchar(128)"),
                            col("service_date", "date", false), col("exception_type", "tinyint", false)),
                    List.of("dataset_id", "service_id", "service_date"),
                    List.of(new IndexSpec(false,
                            List.of("dataset_id", "service_date", "exception_type", "service_id"))),
                    List.of()),
            new TableSpec("gtfs_shape_point",
                    List.of(col("dataset_id", "bigint", false), id("shape_id", "varchar(128)"),
                            col("shape_pt_sequence", "int", false), col("shape_pt_lat", "decimal(10,7)", false),
                            col("shape_pt_lon", "decimal(10,7)", false)),
                    List.of("dataset_id", "shape_id", "shape_pt_sequence"), List.of(), List.of()),
            new TableSpec("gtfs_translation",
                    List.of(col("dataset_id", "bigint", false), col("row_no", "int", false),
                            col("table_name", "varchar(128)", false), col("field_name", "varchar(128)", false),
                            col("language", "varchar(32)", false), col("translation", "text", false),
                            col("record_id", "varchar(128)", false)),
                    List.of("dataset_id", "row_no"), List.of(), List.of())
    );

    private SchemaGuard() {
    }

    private static ColumnSpec col(String name, String columnType, boolean nullable) {
        return new ColumnSpec(name, columnType, nullable, null);
    }

    /** Identifier column: VARCHAR with the binary collation required by the contract. */
    private static ColumnSpec id(String name, String columnType) {
        return new ColumnSpec(name, columnType, false, "utf8mb4_bin");
    }

    private static ColumnSpec idNullable(String name, String columnType) {
        return new ColumnSpec(name, columnType, true, "utf8mb4_bin");
    }

    private static ColumnSpec bin(String name, String columnType, String collation) {
        return new ColumnSpec(name, columnType, false, collation);
    }

    public static List<TableSpec> expectedTables() {
        return EXPECTED;
    }

    /**
     * @param actual table metadata from information_schema (engine, columns, indexes, check constraints)
     * @return human readable violations; empty when migration 1 structure is satisfied
     */
    public static List<String> check(Map<String, TableInfo> actual) {
        List<String> violations = new ArrayList<>();
        for (TableSpec spec : EXPECTED) {
            TableInfo info = actual.get(spec.table());
            if (info == null) {
                violations.add("缺少表 " + spec.table());
                continue;
            }
            if (info.engine() == null || !"innodb".equals(info.engine().toLowerCase(Locale.ROOT))) {
                violations.add("表 " + spec.table() + " 引擎不是 InnoDB: " + info.engine());
            }
            checkColumns(spec, info, violations);
            checkPrimaryKey(spec, info, violations);
            checkIndexes(spec, info, violations);
            checkConstraints(spec, info, violations);
        }
        return violations;
    }

    private static void checkColumns(TableSpec spec, TableInfo info, List<String> violations) {
        for (ColumnSpec column : spec.columns()) {
            ColumnInfo actualColumn = info.columns().get(column.name());
            if (actualColumn == null) {
                violations.add("表 " + spec.table() + " 缺少列 " + column.name());
                continue;
            }
            if (!column.columnType().equalsIgnoreCase(actualColumn.columnType())) {
                violations.add("表 " + spec.table() + " 列 " + column.name() + " 类型不兼容: 期望 "
                        + column.columnType() + "，实际 " + actualColumn.columnType());
            }
            if (column.nullable() != actualColumn.nullable()) {
                violations.add("表 " + spec.table() + " 列 " + column.name() + " 可空性不兼容: 期望 "
                        + (column.nullable() ? "NULL" : "NOT NULL") + "，实际 "
                        + (actualColumn.nullable() ? "NULL" : "NOT NULL"));
            }
            if (column.collation() != null && !column.collation().equalsIgnoreCase(actualColumn.collation())) {
                violations.add("表 " + spec.table() + " 列 " + column.name() + " 排序规则不兼容: 期望 "
                        + column.collation() + "，实际 " + actualColumn.collation());
            }
        }
    }

    private static void checkPrimaryKey(TableSpec spec, TableInfo info, List<String> violations) {
        IndexInfo primary = info.indexes().stream()
                .filter(index -> "PRIMARY".equalsIgnoreCase(index.name()))
                .findFirst().orElse(null);
        if (primary == null) {
            violations.add("表 " + spec.table() + " 缺少主键");
            return;
        }
        if (!primary.columns().equals(spec.primaryKey())) {
            violations.add("表 " + spec.table() + " 主键不兼容: 期望 (" + String.join(",", spec.primaryKey())
                    + ")，实际 (" + String.join(",", primary.columns()) + ")");
        }
    }

    private static void checkIndexes(TableSpec spec, TableInfo info, List<String> violations) {
        for (IndexSpec required : spec.indexes()) {
            boolean found = false;
            for (IndexInfo index : info.indexes()) {
                if (index.unique() != required.unique()) {
                    continue;
                }
                if (index.columns().size() < required.columns().size()) {
                    continue;
                }
                if (index.columns().subList(0, required.columns().size()).equals(required.columns())) {
                    found = true;
                    break;
                }
            }
            if (!found) {
                violations.add("表 " + spec.table() + " 缺少"
                        + (required.unique() ? "唯一索引/约束" : "索引") + " ("
                        + String.join(",", required.columns()) + ")");
            }
        }
    }

    private static void checkConstraints(TableSpec spec, TableInfo info, List<String> violations) {
        for (String required : spec.checks()) {
            if (!info.checks().contains(required)) {
                violations.add("表 " + spec.table() + " 缺少状态约束 " + required);
            }
        }
    }

    /** Convenience for tests: builds a fully compatible metadata map from the expected spec. */
    public static Map<String, TableInfo> compatibleSchema() {
        Map<String, TableInfo> schema = new LinkedHashMap<>();
        for (TableSpec spec : EXPECTED) {
            Map<String, ColumnInfo> columns = new LinkedHashMap<>();
            for (ColumnSpec column : spec.columns()) {
                columns.put(column.name(), new ColumnInfo(column.name(), column.columnType(), column.nullable(),
                        column.collation()));
            }
            List<IndexInfo> indexes = new ArrayList<>();
            indexes.add(new IndexInfo("PRIMARY", true, spec.primaryKey()));
            int i = 0;
            for (IndexSpec index : spec.indexes()) {
                indexes.add(new IndexInfo("idx_" + (i++), index.unique(), index.columns()));
            }
            schema.put(spec.table(), new TableInfo(spec.table(), "InnoDB", columns, indexes,
                    new java.util.LinkedHashSet<>(spec.checks())));
        }
        return schema;
    }
}
