package com.railflow.rail;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.railflow.rail.mapper.TimetableMapper;
import com.railflow.rail.mapper.TimetableMapper.ScheduledStop;
import com.railflow.rail.model.DatasetRow;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** Read-only, reproducible model export. Web requests never trust files from the output directory. */
@Component
@Profile("calendar")
public class CalendarCommand implements ApplicationRunner {
    private final DatasetResolver datasets;
    private final TimetableMapper timetable;
    private final ObjectMapper json;
    private final Path directory;

    CalendarCommand(DatasetResolver datasets, TimetableMapper timetable, ObjectMapper json,
                    @Value("${railflow.calendar.dir:.local/data/calendars}") String directory) {
        this.datasets = datasets;
        this.timetable = timetable;
        this.json = json;
        this.directory = Path.of(directory);
    }

    record Trip(String name, String service, String shape, String calls) {}
    record Snapshot(String version, String sha256, CalendarModel.Info calendar,
                    Map<String,CalendarModel.Rule> rules, Map<String,Trip> trips,
                    Map<LocalDate,Integer> daily, Map<String,List<LocalDate>> originals,
                    Map<String,List<LocalDate>> projections, int anomalousStops) {}

    static Snapshot snapshot(DatasetRow row, CalendarModel model, List<ScheduledStop> stops) {
        Map<String,List<LocalDate>> originals = new TreeMap<>(), projected = new TreeMap<>();
        for (var day : model.days) {
            var target = day.source.equals("ORIGINAL") ? originals : projected;
            target.computeIfAbsent(day.serviceId, k -> new ArrayList<>()).add(day.serviceDate);
        }
        Map<String,List<ScheduledStop>> grouped = new TreeMap<>();
        for (var stop : stops) grouped.computeIfAbsent(stop.tripId,k -> new ArrayList<>()).add(stop);
        Map<String,Trip> trips = new TreeMap<>();
        Map<String,Integer> weights = new TreeMap<>();
        int anomalous = 0;
        for (var entry : grouped.entrySet()) {
            var calls=entry.getValue();
            var first=calls.get(0);
            if (calls.size()<2 || !model.rules.containsKey(first.serviceId)) {
                throw new IllegalStateException("车次与时刻或日历未关联");
            }
            var signature = new StringBuilder();
            int previous = -1;
            for (var stop : calls) {
                if (stop.arrivalSeconds > stop.departureSeconds || stop.arrivalSeconds < previous) anomalous++;
                previous = stop.departureSeconds;
                signature.append(stop.stopId).append(':').append(stop.arrivalSeconds)
                        .append(':').append(stop.departureSeconds).append('|');
            }
            weights.merge(first.serviceId,1,Integer::sum);
            trips.put(entry.getKey(),new Trip(first.tripShortName, first.serviceId, first.shapeId, signature.toString()));
        }
        model.rules.forEach((id,rule) -> {
            if (weights.getOrDefault(id,0) != rule.trips()) throw new IllegalStateException("缺少停站数据");
        });
        return new Snapshot(row.versionName,row.sha256,model.info,model.rules,trips,model.daily,originals,
                projected,anomalous);
    }

    @Override public void run(ApplicationArguments args) throws Exception {
        var row = datasets.resolveActive().row();
        var data = snapshot(row,datasets.calendar(row),timetable.findStops(row.id));
        Files.createDirectories(directory);
        if (!row.sha256.matches("[0-9a-fA-F]{64}")) throw new IllegalStateException("版本摘要无效");
        var target=directory.resolve(row.sha256 + "-" + CalendarModel.VERSION + ".json");
        var temp=Files.createTempFile(directory,"calendar-", ".tmp");
        try {
            json.writeValue(temp.toFile(),data);
            if (!data.equals(json.readValue(temp.toFile(), Snapshot.class))) {
                throw new IllegalStateException("日历快照回读不一致");
            }
            Files.move(temp,target, StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temp);
        }
        System.out.println(json.writeValueAsString(Map.of("file",target.toString(),"trips",data.trips.size(),
                "calendar",data.calendar,"anomalousStops",data.anomalousStops)));
    }
}
