package com.railflow.cli;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.railflow.importer.FixedPackage;
import com.railflow.importer.NamedLock;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.sql.Connection;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** Portable data excludes local dataset keys, import timestamps and all user tables. */
@Component
@Profile("supplement")
public class SupplementCommand implements ApplicationRunner {
    private static final Map<String, Integer> COUNTS = Map.of(
            "HISTORICAL_MATCH", 609, "HISTORICAL_PROXY", 22, "INFERRED_UNVERIFIED", 1980);
    private final DataSource source;
    private final ObjectMapper json;
    private final String action;
    private final Path file;
    private final String expected;

    public SupplementCommand(DataSource source, ObjectMapper json,
            @Value("${railflow.data.action}") String action,
            @Value("${railflow.data.file}") String file,
            @Value("${railflow.data.digest:}") String expected) {
        this.source = source;
        this.json = json;
        this.action = action;
        this.file = Path.of(file);
        this.expected = expected;
    }

    record Row(String trip, String route, String type, String method, int points,
               String geometry, String sha256, JsonNode provenance) {}

    @Override
    public void run(ApplicationArguments args) {
        Map<String, Object> summary;
        try (var db = source.getConnection()) {
            require(NamedLock.acquire(db) == 1, "IMPORT_IN_PROGRESS");
            try {
                db.setAutoCommit(false);
                summary = execute(db);
                db.commit();
            } catch (Exception e) {
                db.rollback();
                throw e;
            } finally {
                NamedLock.release(db);
            }
        } catch (Exception e) {
            String reason = e instanceof InvalidData ? e.getMessage() : e.getClass().getSimpleName();
            CliOutput.emit(json, Map.of("result", "FAILED", "errorCode", reason), 1);
            return;
        }
        CliOutput.emit(json, summary, 0);
    }

    private Map<String, Object> execute(Connection db) throws Exception {
        long dataset;
        try (var s = db.createStatement(); var rs = s.executeQuery("""
                SELECT id, version_name, sha256 FROM dataset_active a
                JOIN dataset_version v ON a.dataset_id=v.id WHERE status='ACTIVE'
                """)) {
            require(rs.next() && FixedPackage.RELEASE_NAME.equals(rs.getString(2))
                    && FixedPackage.SHA256.equalsIgnoreCase(rs.getString(3)), "WRONG_DATASET");
            dataset = rs.getLong(1);
        }
        var missing = new HashMap<String, String>();
        int original = 0;
        try (var s = db.createStatement(); var rs = s.executeQuery(
                "SELECT trip_id,route_id,shape_id FROM gtfs_trip WHERE dataset_id=" + dataset)) {
            while (rs.next()) {
                if (rs.getString(3) == null) missing.put(rs.getString(1), rs.getString(2));
                else original++;
            }
        }
        require(original == 9195 && missing.size() == 2611, "BASE_COUNTS");
        try (var s = db.prepareStatement("""
                SELECT count(*), sum(n), min(n) FROM (
                    SELECT shape_id, count(*) n FROM gtfs_shape_point
                    WHERE dataset_id=? GROUP BY shape_id
                ) shapes
                """)) {
            s.setLong(1, dataset);
            try (var r = s.executeQuery()) {
                require(r.next() && r.getInt(1) == 7421 && r.getLong(2) == 4612246
                        && r.getInt(3) >= 2, "BASE_SHAPES");
            }
        }
        String result;
        String digest;
        if ("export".equals(action)) {
            Path tmp = Files.createTempFile(file.toAbsolutePath().getParent(), "geometry-", ".part");
            try {
                try (var out = new GZIPOutputStream(Files.newOutputStream(tmp))) {
                    digest = snapshot(db, dataset, missing, out);
                }
                Files.move(tmp, file);
            } finally {
                Files.deleteIfExists(tmp);
            }
            result = "EXPORTED";
        } else {
            require("verify".equals(action) || "import".equals(action), "UNKNOWN_ACTION");
            require(expected.matches("[a-fA-F0-9]{64}"), "DIGEST_REQUIRED");
            boolean empty;
            try (var s = db.createStatement(); var r = s.executeQuery(
                    "SELECT 1 FROM rail_geometry_supplement WHERE dataset_id=" + dataset + " LIMIT 1")) {
                empty = !r.next();
            }
            if ("import".equals(action) && empty) {
                insert(db, dataset, new HashMap<>(missing));
                result = "IMPORTED";
            } else {
                result = "VERIFIED";
            }
            digest = snapshot(db, dataset, missing, OutputStream.nullOutputStream());
            require(expected.equalsIgnoreCase(digest), "CONTENT_MISMATCH");
        }
        return Map.of("result", result, "contentSha256", digest, "counts", COUNTS, "totalTrips", 11806);
    }

    // Stable JSON lines in binary trip-id order, independent of gzip timestamps and local IDs.
    private String snapshot(Connection db, long dataset, Map<String, String> missing, OutputStream out)
            throws Exception {
        var digest = MessageDigest.getInstance("SHA-256");
        var sink = new DigestOutputStream(out, digest);
        var counts = new HashMap<String, Integer>();
        try (var s = db.prepareStatement("""
                SELECT trip_id,route_id,source_type,method,point_count,geometry_geojson,geometry_sha256,provenance
                FROM rail_geometry_supplement WHERE dataset_id=? ORDER BY trip_id
                """)) {
            s.setLong(1, dataset);
            s.setFetchSize(Integer.MIN_VALUE);
            try (var rs = s.executeQuery()) {
                while (rs.next()) {
                    var row = new Row(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4),
                            rs.getInt(5), rs.getString(6), rs.getString(7), json.readTree(rs.getString(8)));
                    validate(row, missing);
                    counts.merge(row.type(), 1, Integer::sum);
                    sink.write(json.writeValueAsBytes(row));
                    sink.write(10);
                }
            }
        }
        require(missing.isEmpty() && COUNTS.equals(counts), "INCOMPLETE_OR_CONFLICTING_DATA");
        return HexFormat.of().formatHex(digest.digest());
    }

    void validate(Row row, Map<String, String> missing) throws Exception {
        require(row.route() != null && row.route().equals(missing.remove(row.trip())), "TRIP_MISMATCH");
        var props = row.provenance().path("properties");
        require(COUNTS.containsKey(row.type()) && row.type().equals(props.path("status").asText())
                && row.trip().equals(props.path("trip_id").asText())
                && row.route().equals(props.path("route_id").asText())
                && FixedPackage.RELEASE_NAME.equals(props.path("base_version").asText())
                && row.method().equals(props.path("method").asText()), "INVALID_SOURCE");
        var bytes = row.geometry().getBytes(StandardCharsets.UTF_8);
        require(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))
                .equals(row.sha256()), "GEOMETRY_HASH");
        var line = json.readTree(bytes);
        var points = line.path("coordinates");
        require("LineString".equals(line.path("type").asText()) && points.isArray()
                && row.points() >= 2 && points.size() == row.points()
                && row.points() == props.path("point_count").asInt(), "INVALID_LINE");
        for (var p : points) {
            require(p.isArray() && p.size() == 2 && p.get(0).isNumber() && p.get(1).isNumber()
                    && Math.abs(p.get(0).asDouble()) <= 180 && Math.abs(p.get(1).asDouble()) <= 90,
                    "INVALID_POSITION");
        }
    }

    private void insert(Connection db, long dataset, Map<String, String> missing) throws Exception {
        try (var in = new BufferedReader(new InputStreamReader(
                new GZIPInputStream(Files.newInputStream(file)), StandardCharsets.UTF_8));
             var s = db.prepareStatement("""
                INSERT INTO rail_geometry_supplement
                (dataset_id,trip_id,route_id,source_type,method,point_count,geometry_geojson,geometry_sha256,provenance)
                VALUES (?,?,?,?,?,?,?,?,?)
                """)) {
            String line;
            while ((line = in.readLine()) != null) {
                var row = json.readValue(line, Row.class);
                validate(row, missing);
                s.setLong(1, dataset);
                s.setString(2, row.trip());
                s.setString(3, row.route());
                s.setString(4, row.type());
                s.setString(5, row.method());
                s.setInt(6, row.points());
                s.setString(7, row.geometry());
                s.setString(8, row.sha256());
                s.setString(9, json.writeValueAsString(row.provenance()));
                s.executeUpdate();
            }
        }
        require(missing.isEmpty(), "INCOMPLETE_FILE");
    }

    private static void require(boolean valid, String reason) {
        if (!valid) throw new InvalidData(reason);
    }

    static final class InvalidData extends IllegalArgumentException {
        InvalidData(String reason) { super(reason); }
    }
}
