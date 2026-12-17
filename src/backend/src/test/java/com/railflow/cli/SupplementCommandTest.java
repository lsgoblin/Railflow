package com.railflow.cli;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.railflow.importer.FixedPackage;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import org.junit.jupiter.api.Test;

class SupplementCommandTest {
    private final ObjectMapper json = new ObjectMapper();
    private final SupplementCommand command = new SupplementCommand(null, json, "verify", "sample", "");
    private final Map<String, String> missing = new HashMap<>(Map.of("0001A", "G1"));

    private SupplementCommand.Row sample(String coordinates, String source) throws Exception {
        var meta = json.createObjectNode();
        meta.putObject("properties").put("status", source).put("base_version", FixedPackage.RELEASE_NAME)
                .put("trip_id", "0001A").put("route_id", "G1").put("point_count", 2).put("method", "track0");
        var geometry = "{\"type\":\"LineString\",\"coordinates\":" + coordinates + "}";
        var hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(geometry.getBytes(StandardCharsets.UTF_8)));
        return new SupplementCommand.Row("0001A", "G1", "INFERRED_UNVERIFIED", "track0", 2, geometry, hash, meta);
    }

    @Test void preservesIdentifiersAndRejectsDuplicateTrips() throws Exception {
        var row = sample("[[110,30],[111,31]]", "INFERRED_UNVERIFIED");
        assertDoesNotThrow(() -> command.validate(row, missing));
        assertThrows(SupplementCommand.InvalidData.class, () -> command.validate(row, missing));
    }

    @Test void rejectsMislabeledSource() {
        assertThrows(SupplementCommand.InvalidData.class,
                () -> command.validate(sample("[[110,30],[111,31]]", "HISTORICAL_MATCH"), missing));
    }

    @Test void rejectsOutOfRangeEvenWithMatchingDigest() {
        assertThrows(SupplementCommand.InvalidData.class,
                () -> command.validate(sample("[[110,91],[111,31]]", "INFERRED_UNVERIFIED"), missing));
    }

    @Test void rejectsTruncatedLine() {
        assertThrows(SupplementCommand.InvalidData.class,
                () -> command.validate(sample("[[110,30]]", "INFERRED_UNVERIFIED"), missing));
    }
}
