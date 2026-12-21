package com.railflow.geometry;

import com.railflow.geometry.SegmentGeometryCalculator.Point;
import com.railflow.geometry.SegmentGeometryCalculator.Result;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Offline-checked OSM rail sections for one fixed timetable. Never mutate the imported shape. */
public final class LocalRail {
    private static final String VERSION = "gtfs-20261116-085531";
    public record Stop(String code, int sequence, int arrival, int departure, Point position) {}
    private record Section(String shape, int left, int right, List<Point> points, String fingerprint,
                           String ambiguousTerminal) {}
    private static final Map<String, Section> SECTIONS = load();

    private LocalRail() {}

    private static Map<String, Section> load() {
        var paths = new HashMap<String, List<Point>>();
        var sections = new HashMap<String, Section>();
        var stream = LocalRail.class.getResourceAsStream("/gtfs/" + VERSION + "-local-rail.txt");
        try (var reader = new BufferedReader(new InputStreamReader(Objects.requireNonNull(stream), StandardCharsets.UTF_8))) {
            String row;
            while ((row = reader.readLine()) != null) {
                int equals = row.indexOf('=');
                if (equals >= 0) {
                    var points = new ArrayList<Point>();
                    for (String pair : row.substring(equals + 1).split(";")) {
                        String[] xy = pair.split(",");
                        var point = new Point(Double.parseDouble(xy[0]), Double.parseDouble(xy[1]));
                        if (!SegmentGeometryCalculator.isFinite(point)) throw new IOException("Invalid local point");
                        points.add(point);
                    }
                    if (points.size() < 2 || paths.put(row.substring(0, equals), List.copyOf(points)) != null) {
                        throw new IOException("Invalid local rail path");
                    }
                } else {
                    String[] f = row.split(",");
                    var section = new Section(f[1], Integer.parseInt(f[2]), Integer.parseInt(f[3]), paths.get(f[4]),
                            f[5], f.length == 8 ? f[7] : null);
                    double peak = Double.parseDouble(f[6]);
                    if (section.points == null || !(peak > 0 && peak <= 400) || sections.put(f[0], section) != null) {
                        throw new IOException("Invalid local rail section");
                    }
                }
            }
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        }
        return Map.copyOf(sections);
    }

    // Bind the cut indices and offline travel-time checks to the exact ordered inputs.
    private static String fingerprint(List<Point> line, List<Stop> stops) {
        var text = new StringBuilder();
        for (Point p : line) text.append(p.lat()).append(',').append(p.lon()).append(';');
        for (Stop s : stops) {
            text.append(s.code).append(',').append(s.sequence).append(',').append(s.arrival).append(',')
                    .append(s.departure).append(',').append(s.position.lat()).append(',').append(s.position.lon()).append(';');
        }
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(text.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    public static Result retry(String version, String trip, String shape, List<Point> line, List<Stop> stops,
                               int board, int alight, Result original) {
        if (!VERSION.equals(version) || original.ready()) return original;
        var section = SECTIONS.get(trip);
        if (section == null || !section.shape.equals(shape) || section.left < -1 || section.right > line.size()
                || section.left >= section.right) return original;
        // An ambiguous interval can only be reprojected at the independently reconstructed terminal.
        if (section.ambiguousTerminal != null) {
            if (!"BOUNDARY_AMBIGUOUS".equals(original.reason())) return original;
            boolean prefix = section.left == -1 && board == 0 && section.ambiguousTerminal.equals(stops.get(board).code);
            boolean suffix = section.right == line.size() && alight == stops.size() - 1
                    && section.ambiguousTerminal.equals(stops.get(alight).code);
            if (!prefix && !suffix) return original;
        } else if (!"BOUNDARY_UNRESOLVED".equals(original.reason())) return original;
        if (!section.fingerprint.equals(fingerprint(line, stops))) return original;

        // -1 and line.size() indicate a missing prefix or suffix respectively.
        var route = new ArrayList<>(line.subList(0, section.left + 1));
        route.addAll(section.points);
        route.addAll(line.subList(section.right, line.size()));
        var stations = stops.stream().map(Stop::position).toList();
        var clipped = new SegmentGeometryCalculator().compute(route, stations, board, alight);
        if (section.ambiguousTerminal != null) return clipped.ready() ? clipped : original;
        var result = StationProxies.retry(version, route, stops.stream().map(Stop::code).toList(),
                stations, board, alight, clipped).result();
        return result.ready() ? result : original;
    }
}
