package com.railflow.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Regression for tasks 20261118-17 and 25: an incompatible pre-existing table must not be reported
 * as a successful migration. Same column names are not enough — engine, types, nullability,
 * identifier collation, primary key, indexes and status CHECK constraints must match as well.
 * The live counter examples run against the dedicated test database separately.
 */
class SchemaGuardTest {

    @Test
    void compatibleSchemaHasNoViolations() {
        assertEquals(List.of(), SchemaGuard.check(SchemaGuard.compatibleSchema()));
    }

    @Test
    void missingTableIsReported() {
        Map<String, SchemaGuard.TableInfo> schema = SchemaGuard.compatibleSchema();
        schema.remove("gtfs_trip");
        List<String> violations = SchemaGuard.check(schema);
        assertEquals(1, violations.size());
        assertTrue(violations.get(0).contains("gtfs_trip"));
    }

    @Test
    void unknownOnlyTableIsReported() {
        // Original counter example: pre-created gtfs_trip with only unknown_column.
        Map<String, SchemaGuard.TableInfo> schema = SchemaGuard.compatibleSchema();
        schema.put("gtfs_trip", new SchemaGuard.TableInfo("gtfs_trip", "InnoDB",
                Map.of("unknown_column", new SchemaGuard.ColumnInfo("unknown_column", "int", true, null)),
                List.of(), Set.of()));
        List<String> violations = SchemaGuard.check(schema);
        assertTrue(violations.stream().anyMatch(v -> v.contains("gtfs_trip") && v.contains("缺少列")));
        assertTrue(violations.stream().anyMatch(v -> v.contains("缺少主键")));
    }

    @Test
    void sameColumnNamesWithIncompatibleStructureIsReported() {
        // Task 25 counter example: same column names but INT identifiers, MyISAM and no key/index.
        Map<String, SchemaGuard.TableInfo> schema = SchemaGuard.compatibleSchema();
        Map<String, SchemaGuard.ColumnInfo> columns = new LinkedHashMap<>();
        for (SchemaGuard.ColumnSpec spec : SchemaGuard.expectedTables().stream()
                .filter(table -> table.table().equals("gtfs_trip")).findFirst().orElseThrow().columns()) {
            columns.put(spec.name(), new SchemaGuard.ColumnInfo(spec.name(), "int", false, null));
        }
        schema.put("gtfs_trip", new SchemaGuard.TableInfo("gtfs_trip", "MyISAM", columns, List.of(), Set.of()));
        List<String> violations = SchemaGuard.check(schema);
        assertTrue(violations.stream().anyMatch(v -> v.contains("引擎不是 InnoDB")));
        assertTrue(violations.stream().anyMatch(v -> v.contains("类型不兼容")));
        assertTrue(violations.stream().anyMatch(v -> v.contains("排序规则不兼容")));
        assertTrue(violations.stream().anyMatch(v -> v.contains("缺少主键")));
        assertTrue(violations.stream().anyMatch(v -> v.contains("缺少索引")));
    }

    @Test
    void wrongNullabilityAndCollationAreReported() {
        Map<String, SchemaGuard.TableInfo> schema = SchemaGuard.compatibleSchema();
        SchemaGuard.TableInfo trip = schema.get("gtfs_trip");
        Map<String, SchemaGuard.ColumnInfo> columns = new LinkedHashMap<>(trip.columns());
        columns.put("trip_id", new SchemaGuard.ColumnInfo("trip_id", "varchar(128)", true, "utf8mb4_0900_ai_ci"));
        schema.put("gtfs_trip", new SchemaGuard.TableInfo("gtfs_trip", trip.engine(), columns, trip.indexes(),
                trip.checks()));
        List<String> violations = SchemaGuard.check(schema);
        assertTrue(violations.stream().anyMatch(v -> v.contains("可空性不兼容")));
        assertTrue(violations.stream().anyMatch(v -> v.contains("排序规则不兼容")));
    }

    @Test
    void missingCheckConstraintIsReported() {
        Map<String, SchemaGuard.TableInfo> schema = SchemaGuard.compatibleSchema();
        SchemaGuard.TableInfo version = schema.get("dataset_version");
        schema.put("dataset_version", new SchemaGuard.TableInfo("dataset_version", version.engine(),
                version.columns(), version.indexes(), new LinkedHashSet<>()));
        List<String> violations = SchemaGuard.check(schema);
        assertTrue(violations.stream().anyMatch(v -> v.contains("ck_dataset_version_status")));
    }

    @Test
    void missingUniqueKeyIsReported() {
        Map<String, SchemaGuard.TableInfo> schema = SchemaGuard.compatibleSchema();
        SchemaGuard.TableInfo version = schema.get("dataset_version");
        List<SchemaGuard.IndexInfo> indexes = new ArrayList<>();
        for (SchemaGuard.IndexInfo index : version.indexes()) {
            if (!index.unique() || !index.columns().equals(List.of("version_name"))) {
                indexes.add(index);
            }
        }
        schema.put("dataset_version", new SchemaGuard.TableInfo("dataset_version", version.engine(),
                version.columns(), indexes, version.checks()));
        List<String> violations = SchemaGuard.check(schema);
        assertTrue(violations.stream().anyMatch(v -> v.contains("唯一索引")));
    }

    @Test
    void extraColumnsAreAllowed() {
        Map<String, SchemaGuard.TableInfo> schema = SchemaGuard.compatibleSchema();
        SchemaGuard.TableInfo stop = schema.get("gtfs_stop");
        Map<String, SchemaGuard.ColumnInfo> columns = new LinkedHashMap<>(stop.columns());
        columns.put("future_column", new SchemaGuard.ColumnInfo("future_column", "int", true, null));
        schema.put("gtfs_stop", new SchemaGuard.TableInfo("gtfs_stop", stop.engine(), columns, stop.indexes(),
                stop.checks()));
        assertEquals(List.of(), SchemaGuard.check(schema));
    }
}
