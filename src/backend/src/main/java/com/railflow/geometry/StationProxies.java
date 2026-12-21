package com.railflow.geometry;

import com.railflow.geometry.SegmentGeometryCalculator.Point;
import com.railflow.geometry.SegmentGeometryCalculator.Result;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static com.railflow.geometry.SegmentGeometryCalculator.*;

/** Fixed-release projection hints. The GTFS line and station directory remain unchanged. */
public final class StationProxies {
    private static final String VERSION = "gtfs-20261116-085531";
    private record Station(String code, Point original) {}
    private record Estimate(Point point, String source) {}
    public record Attempt(Result result, boolean usesOsm) {}
    private static final Map<Station, Estimate> ESTIMATES = load();

    private StationProxies() {}

    private static Map<Station, Estimate> load() {
        var estimates = new HashMap<Station, Estimate>();
        var stream = StationProxies.class.getResourceAsStream("/gtfs/" + VERSION + "-station-proxies.csv");
        try (var reader = new BufferedReader(new InputStreamReader(Objects.requireNonNull(stream), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                String[] fields = line.split(",", -1);
                if (fields.length != 8) throw new IllegalStateException("Invalid station proxy row");
                Point original = new Point(Double.parseDouble(fields[2]), Double.parseDouble(fields[3]));
                Point estimate = new Point(Double.parseDouble(fields[5]), Double.parseDouble(fields[6]));
                if (!isFinite(original) || !isFinite(estimate)
                        || !fields[4].matches("(GTFS|END|OSM|SHARED_OSM)_[0-9]+")
                        || estimates.put(new Station(fields[0], original), new Estimate(estimate, fields[4])) != null) {
                    throw new IllegalStateException("Invalid or duplicate station proxy: " + fields[0]);
                }
            }
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
        return Map.copyOf(estimates);
    }

    public static Attempt retry(String version, List<Point> raw, List<String> codes, List<Point> stations,
                               int board, int alight, Result original) {
        var unchanged = new Attempt(original, false);
        if (!VERSION.equals(version) || !"BOUNDARY_UNRESOLVED".equals(original.reason())) return unchanged;
        List<Point> line = dedupeAdjacent(raw);
        double[] meters = cumulative(line);
        // A single projection shared by two distinct stops produces a zero-length interval.
        Point start = stations.get(board);
        boolean collapsed = !codes.get(board).equals(codes.get(alight)) && start.equals(stations.get(alight))
                && candidatesForStop(line, meters, start).size() == 1;
        var corrected = new ArrayList<>(stations);
        boolean changed = false;
        boolean usesOsm = false;
        for (int i = 0; i < stations.size(); i++) {
            Point station = stations.get(i);
            Estimate estimate = ESTIMATES.get(new Station(codes.get(i), station));
            if (estimate == null) continue;
            if (estimate.source().startsWith("SHARED_OSM_")) {
                if (!collapsed || !station.equals(start)) continue;
            } else if (!candidatesForStop(line, meters, station).isEmpty()) continue;
            corrected.set(i, estimate.point());
            usesOsm |= estimate.source().contains("OSM_");
            changed = true;
        }
        if (!changed) return unchanged;
        Result retry = new SegmentGeometryCalculator().compute(line, corrected, board, alight);
        return retry.ready() ? new Attempt(retry, usesOsm) : unchanged;
    }
}
