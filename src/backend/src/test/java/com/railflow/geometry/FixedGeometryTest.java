package com.railflow.geometry;

import com.railflow.geometry.SegmentGeometryCalculator.Point;
import com.railflow.importer.CsvReader;
import com.railflow.importer.FixedPackage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.io.IOException;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.function.Consumer;
import java.util.zip.ZipFile;

import static org.junit.jupiter.api.Assertions.*;

class FixedGeometryTest {
    private static int seconds(String time) {
        var parts = time.split(":");
        return Integer.parseInt(parts[0]) * 3600 + Integer.parseInt(parts[1]) * 60 + Integer.parseInt(parts[2]);
    }

    private static void read(ZipFile zip, String table, Consumer<String[]> accept) throws IOException {
        try (var reader = new CsvReader(new InputStreamReader(
                zip.getInputStream(zip.getEntry(table + ".txt")), StandardCharsets.UTF_8))) {
            reader.nextRecord();
            String[] row;
            while ((row = reader.nextRecord()) != null) accept.accept(row);
        }
    }

    private static double coordinate(String text) {
        return BigDecimal.valueOf(Double.parseDouble(text)).setScale(7, RoundingMode.HALF_UP).doubleValue();
    }

    @Test
    @EnabledIfSystemProperty(named = "railflow.geometry.zip", matches = ".+")
    void replayOriginalTripsAtDatabasePrecision() throws IOException {
        var stations = new HashMap<String, Point>();
        var shapes = new HashMap<String, List<Point>>();
        var trips = new HashMap<String, String>();
        var codes = new HashMap<String, List<String>>();
        var schedules = new HashMap<String, List<LocalRail.Stop>>();
        try (var zip = new ZipFile(System.getProperty("railflow.geometry.zip"))) {
            read(zip, "stops", r -> stations.put(r[0], new Point(coordinate(r[2]), coordinate(r[3]))));
            read(zip, "trips", r -> {
                if (!r[5].isEmpty()) trips.put(r[2], r[5]);
            });
            read(zip, "stop_times", r -> {
                codes.computeIfAbsent(r[0], k -> new ArrayList<>()).add(r[3]);
                schedules.computeIfAbsent(r[0], k -> new ArrayList<>()).add(new LocalRail.Stop(
                        r[3], Integer.parseInt(r[4]), seconds(r[1]), seconds(r[2]), stations.get(r[3])));
            });
            read(zip, "shapes", r -> shapes.computeIfAbsent(r[0], k -> new ArrayList<>())
                    .add(new Point(coordinate(r[1]), coordinate(r[2]))));
        }

        assertEquals(9195, trips.size());
        // Full trips previously rejected due to multiple local projections at one boundary.
        var localPasses = List.of("43000C895601", "43000C896802", "43000C897002", "4f000C896202", "6c000G62310W");
        assertTrue(trips.keySet().containsAll(localPasses));
        var calculator = new SegmentGeometryCalculator();
        int original = 0, estimated = 0, osm = 0, ambiguous = 0, unresolved = 0, recovered = 0, disambiguated = 0;
        for (var trip : trips.entrySet()) {
            var line = shapes.get(trip.getValue());
            var stops = codes.get(trip.getKey());
            var positions = stops.stream().map(stations::get).toList();
            int last = stops.size() - 1;
            var before = calculator.compute(line, positions, 0, last);
            if (localPasses.contains(trip.getKey())) assertTrue(before.ready(), trip.getKey());
            var attempt = StationProxies.retry(FixedPackage.RELEASE_NAME, line, stops, positions, 0, last, before);
            var schedule = schedules.get(trip.getKey());
            var result = LocalRail.retry(FixedPackage.RELEASE_NAME, trip.getKey(), trip.getValue(),
                    line, schedule, 0, last, attempt.result());
            if (result != attempt.result()) {
                assertTrue(result.ready());
                assertSame(before, LocalRail.retry("other", trip.getKey(), trip.getValue(), line, schedule, 0, last, before));
                assertSame(before, LocalRail.retry(FixedPackage.RELEASE_NAME, trip.getKey(), "other", line,
                        schedule, 0, last, before));
                var changed = new ArrayList<>(schedule);
                var s = schedule.get(0);
                changed.set(0, new LocalRail.Stop(s.code(), s.sequence(), s.arrival(), s.departure() + 1, s.position()));
                assertSame(before, LocalRail.retry(FixedPackage.RELEASE_NAME, trip.getKey(), trip.getValue(), line,
                        changed, 0, last, before));
                int target;
                if ("BOUNDARY_AMBIGUOUS".equals(before.reason())) {
                    target = stops.indexOf("SYT");
                    assertTrue(target == 0 || target == last);
                    disambiguated++;
                } else {
                    assertEquals("BOUNDARY_UNRESOLVED", before.reason());
                    target = stops.contains("KBA") ? stops.indexOf("KBA") : stops.indexOf("COE");
                    if (target < 0) {
                        var terminals = List.of("YWH", "VTR", "VET", "PYA");
                        target = terminals.contains(stops.get(0)) ? 0 : last;
                        assertTrue(terminals.contains(stops.get(target)));
                    }
                }
                assertTrue(target >= 0);
                for (int i = Math.max(0, target - 1); i < Math.min(target + 1, last); i++) {
                    var interval = calculator.compute(line, positions, i, i + 1);
                    var segment = LocalRail.retry(FixedPackage.RELEASE_NAME, trip.getKey(), trip.getValue(),
                            line, schedule, i, i + 1, interval);
                    assertTrue(segment.ready(), trip.getKey());
                    int duration = schedule.get(i + 1).arrival() - schedule.get(i).departure();
                    double metres = 0;
                    Point previous = null;
                    for (double[] xy : segment.points()) {
                        var point = new Point(xy[1], xy[0]);
                        if (previous != null) metres += SegmentGeometryCalculator.haversine(previous, point);
                        previous = point;
                    }
                    assertTrue(metres > 0 && duration > 0 && metres * 3.6 / duration <= 400, trip.getKey());
                }
                recovered++;
            }
            if (before.ready()) {
                assertSame(before, attempt.result());
                original++;
            } else if ("BOUNDARY_AMBIGUOUS".equals(before.reason())) {
                assertSame(before, attempt.result());
                ambiguous++;
            } else if (!attempt.result().ready()) {
                assertEquals("BOUNDARY_UNRESOLVED", attempt.result().reason());
                unresolved++;
            } else if (attempt.usesOsm()) {
                osm++;
            } else {
                estimated++;
            }
        }
        assertEquals(8223, original);
        assertEquals(553, estimated);
        assertEquals(217, osm);
        assertEquals(70, ambiguous);
        assertEquals(132, unresolved);
        assertEquals(134, recovered);
        assertEquals(34, disambiguated);
    }
}
