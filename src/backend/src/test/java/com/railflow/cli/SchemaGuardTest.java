package com.railflow.cli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Regression for task 20261118-17: an incompatible pre-existing table must not be reported as a
 * successful migration. The check is pure so it runs without a database; the live counter example
 * (bad {@code gtfs_trip} table) is exercised against the dedicated test database separately.
 */
class SchemaGuardTest {

    private static Map<String, Set<String>> completeSchema() {
        Map<String, Set<String>> actual = new LinkedHashMap<>();
        for (SchemaGuard.TableSpec spec : SchemaGuard.expectedTables()) {
            actual.put(spec.table(), spec.columns());
        }
        return actual;
    }

    @Test
    void completeSchemaHasNoViolations() {
        assertEquals(List.of(), SchemaGuard.check(completeSchema()));
    }

    @Test
    void missingTableIsReported() {
        Map<String, Set<String>> actual = completeSchema();
        actual.remove("gtfs_trip");
        List<String> violations = SchemaGuard.check(actual);
        assertEquals(1, violations.size());
        assertTrue(violations.get(0).contains("gtfs_trip"));
    }

    @Test
    void incompatibleExistingTableIsReported() {
        // Counter example of the review: pre-created gtfs_trip with only unknown_column.
        Map<String, Set<String>> actual = completeSchema();
        actual.put("gtfs_trip", Set.of("unknown_column"));
        List<String> violations = SchemaGuard.check(actual);
        assertEquals(1, violations.size());
        assertTrue(violations.get(0).contains("gtfs_trip"));
        assertTrue(violations.get(0).contains("trip_id"));
        assertTrue(violations.get(0).contains("shape_id"));
    }

    @Test
    void extraColumnsAreAllowed() {
        Map<String, Set<String>> actual = completeSchema();
        Set<String> stopColumns = new java.util.LinkedHashSet<>(actual.get("gtfs_stop"));
        stopColumns.add("future_column");
        actual.put("gtfs_stop", stopColumns);
        assertEquals(List.of(), SchemaGuard.check(actual));
    }
}
