package com.railflow.rail;

import com.railflow.importer.FixedPackage;
import com.railflow.rail.mapper.TimetableMapper.ServiceDay;
import com.railflow.rail.mapper.TimetableMapper.ServiceSize;
import com.railflow.rail.model.DatasetRow;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.nio.charset.StandardCharsets;

/** One immutable dataset's service dates. The sparse tail retains every explicit exception. */
public final class CalendarModel {
    // SHA-256 of the independently checked service IDs, multiplicities and 94-day bit strings.
    private static final String AUDITED = "35DD599BE4F5C044A75FD5DD50E2E91535B43A90D74FF59828AC616C8E651035";
    static final int HORIZON = 14;
    static final String VERSION = "cycle-1";
    public record Info(String modelVersion, LocalDate reliableEnd, LocalDate planningEnd,
                       boolean simulationEnabled, Map<String,Integer> counts) {}
    public record Rule(String grade, int observedDays, LocalDate anchor, String pattern,
                       boolean eligible, int trips, String evidence) {
        boolean matches(LocalDate date) {
            return eligible && pattern.charAt(Math.floorMod(ChronoUnit.DAYS.between(anchor, date),
                    pattern.length())) == '1';
        }
    }

    final long datasetId;
    final Info info;
    final Map<String,Rule> rules;
    final Map<LocalDate,Integer> daily;
    final List<ServiceDay> days;
    private final Map<String,Map<LocalDate,String>> sources;

    CalendarModel(DatasetRow dataset, List<ServiceDay> input, List<ServiceSize> sizes) {
        datasetId = dataset.id;
        var weights = new TreeMap<String,Integer>();
        for (var size : sizes) weights.put(size.serviceId(), size.trips());
        var values = new TreeMap<String,Map<LocalDate,String>>();
        var totals = new TreeMap<LocalDate,Integer>();
        for (var d=dataset.coverageStart; !d.isAfter(dataset.coverageEnd); d=d.plusDays(1)) totals.put(d,0);
        List<ServiceDay> runs = new ArrayList<>();
        for (var entry : input) {
            var service = values.computeIfAbsent(entry.serviceId, k -> new HashMap<>());
            if (entry.exceptionType != 1 && entry.exceptionType != 2
                    || service.put(entry.serviceDate, entry.exceptionType == 1 ? "ORIGINAL" : "EXCLUDED") != null) {
                throw new IllegalStateException("开行日历异常");
            }
            if (entry.exceptionType == 1) {
                runs.add(entry);
                totals.merge(entry.serviceDate, weights.getOrDefault(entry.serviceId,0), Integer::sum);
            }
        }
        daily = Collections.unmodifiableMap(totals);
        // Flag a trailing collapse, never infer a licence to simulate from a heuristic alone.
        var end = dataset.coverageEnd;
        int median = totals.values().stream().sorted().skip(totals.size()/2).findFirst().orElse(0);
        while (end.isAfter(dataset.coverageStart) && totals.get(end)*10L < median) end=end.minusDays(1);
        var approved = FixedPackage.RELEASE_NAME.equals(dataset.versionName)
                && FixedPackage.SHA256.equalsIgnoreCase(dataset.sha256)
                && LocalDate.of(2026,11,1).equals(dataset.coverageStart)
                && LocalDate.of(2027,1,30).equals(end)
                && LocalDate.of(2027,2,2).equals(dataset.coverageEnd);
        var counts = new TreeMap<String,Integer>();
        var models = new TreeMap<String,Rule>();
        for (var size : sizes) {
            var service = values.computeIfAbsent(size.serviceId(), k -> new HashMap<>());
            var rule = classify(dataset.coverageStart,end,service,size.trips());
            models.put(size.serviceId(),rule);
            counts.merge(rule.grade(), size.trips(), Integer::sum);
        }
        if (approved) approved = AUDITED.equals(fingerprint(dataset, weights, values));
        approved &= counts.equals(Map.of("A1",8711,"A2",232,"A3",7,"B",407,"C",103,"D",2010,"E",336));
        var through = approved ? end.plusDays(HORIZON) : dataset.coverageEnd;
        info = new Info(VERSION,end,through,approved,Collections.unmodifiableMap(counts));
        rules = Collections.unmodifiableMap(models);
        if (approved) {
            for (var item : models.entrySet()) {
                var service = values.get(item.getKey());
                var rule = item.getValue();
                for (int i=1;i<=HORIZON;i++) {
                    var date=end.plusDays(i);
                    if (!service.containsKey(date) && rule.matches(date)) {
                        var extra = new ServiceDay();
                        extra.serviceId = item.getKey();
                        extra.serviceDate = date;
                        extra.source = "SIMULATED_" + rule.grade();
                        service.put(date,extra.source);
                        runs.add(extra);
                    }
                }
            }
        }
        sources = values;
        days = List.copyOf(runs);
    }

    private static String fingerprint(DatasetRow row, Map<String,Integer> weights,
                                      Map<String,Map<LocalDate,String>> values) {
        var text = new StringBuilder();
        weights.forEach((id, n) -> {
            if (!text.isEmpty()) text.append('\n');
            text.append(id).append(' ').append(n).append(' ');
            for (var date = row.coverageStart; !date.isAfter(row.coverageEnd); date = date.plusDays(1)) {
                text.append("ORIGINAL".equals(values.get(id).get(date)) ? '1' : '0');
            }
        });
        try {
            return HexFormat.of().withUpperCase().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(text.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    String source(String serviceId, LocalDate date) {
        String source = sources.getOrDefault(serviceId,Map.of()).get(date);
        return "EXCLUDED".equals(source) ? null : source;
    }

    static Rule classify(LocalDate start, LocalDate end, Map<LocalDate,String> calendar, int count) {
        int available = (int)Math.min(91, ChronoUnit.DAYS.between(start,end)+1);
        LocalDate first = end.minusDays(available-1);
        var seq = new StringBuilder();
        for (int i=0;i<available;i++) seq.append("ORIGINAL".equals(calendar.get(first.plusDays(i)))?'1':'0');
        String bits=seq.toString();
        for (int n : new int[]{91,56,42,28}) {
            if (available<n) continue;
            var segment=bits.substring(available-n);
            String pattern=period(segment);
            if (pattern.isEmpty()) continue;
            String grade=switch(n) {
                case 91 -> switch(pattern.length()) {case 1 -> "A1"; case 7 -> "A2"; case 2 -> "A3"; default -> "C";};
                case 56 -> validateB(segment) ? "B" : "C";
                case 42 -> "C";
                default -> "E";
            };
            return new Rule(grade,n,end.minusDays(n-1),pattern,grade.startsWith("A")||grade.equals("B"),count,bits);
        }
        return new Rule("D",available,first,"",false,count,bits);
    }

    static String period(String x) {
        if (!x.contains("1")) return "";
        for (int p=1;p<=14;p++) if (x.regionMatches(p, x, 0, x.length()-p)) return x.substring(0,p);
        return "";
    }

    static boolean validateB(String days) {
        String fit=period(days.substring(0,42));
        if (fit.length()!=1 && fit.length()!=7) return false;
        for (int i=42;i<56;i++) if (days.charAt(i)!=fit.charAt(i%fit.length())) return false;
        return true;
    }
}
