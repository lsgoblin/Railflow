package com.railflow.rail;

import com.fasterxml.jackson.databind.JsonNode;
import com.railflow.common.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import java.util.stream.StreamSupport;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;

import static com.railflow.rail.LiveRail.*;

@RestController
@RequestMapping("/api/live")
@Profile("web")
class LiveDirect {
    final LiveRail api;
    final DatasetResolver datasets;
    final CityCatalog catalog;

    LiveDirect(LiveRail api, DatasetResolver datasets, CityCatalog catalog) {
        this.api = api;
        this.datasets = datasets;
        this.catalog = catalog;
    }

    record Node(String cityId, String arrivalStopId, String departureStopId, Integer stayDays) {}
    record Request(String travelDate, List<Node> nodes, String seatType, boolean availableOnly,
                   Integer minimumTransferMinutes, String earliest, String latest) {
        LocalDate validate(CityCatalog.Snapshot directory) {
            check(nodes != null && nodes.size() >= 2 && nodes.size() <= 30);
            check(minimumTransferMinutes == null || minimumTransferMinutes > 0);
            check(seatType == null || !seatType.isBlank() && seatType.length() <= 16);
            for (var node : nodes) {
                check(node != null && node.cityId != null);
                directory.requireCity(node.cityId);
                check(node.stayDays == null || node.stayDays > 0 && node.stayDays <= 1000000);
                for (String id : new String[]{node.arrivalStopId, node.departureStopId})
                    if (id != null) check(directory.stations().containsKey(id)
                            && directory.stations().get(id).cityId().equals(node.cityId));
            }
            for (String time : new String[]{earliest, latest})
                if (time != null) check(time.matches("([01]\\d|2[0-3]):[0-5]\\d"));
            check(earliest == null || latest == null || earliest.compareTo(latest) <= 0);
            return Params.requireIsoDate(travelDate, "travelDate");
        }
        boolean accepts(Train train, boolean first) {
            String time = train.departureAt.toLocalTime().toString();
            return (!first || (earliest == null || earliest.compareTo(time) <= 0)
                    && (latest == null || latest.compareTo(time) >= 0))
                    && (!availableOnly || train.seats.stream().anyMatch(s ->
                    (seatType == null || seatType.equals(s.seatType)) &&
                            Set.of("COUNT","AVAILABLE").contains(s.availability)));
        }
    }
    static void check(boolean valid) {
        if (!valid) throw new ApiException(ErrorCode.VALIDATION_FAILED, "请检查日期、城市、车站与出行条件");
    }
    record End(String query, Map<String,String> names, Stamp source) {}
    record Seat(String seatType, String availability, Integer count, String publishedPrice) {}
    record Train(String trainCode, String trainNo, String fromCode, String toCode, String from, String to,
                 OffsetDateTime departureAt, OffsetDateTime arrivalAt, Boolean canWebBuy, List<Seat> seats,
                 Stamp tickets, Stamp price, String priceError) {}
    record Result(String status, LocalDate travelDate, List<Train> trains, String reason,
                  List<LocalDate> bookingDates, List<Stamp> sources) {}

    End end(CityCatalog.Snapshot directory, Node node, boolean departure) {
        var city = directory.requireCity(node.cityId);
        String lock = departure ? node.departureStopId : node.arrivalStopId;
        String name = city.city().name().replaceFirst("市$", "");
        var reply = api.get("station", Map.of("query", lock == null ? name : lock, "limit","100"));
        Map<String,String> names = new TreeMap<>();
        String preferred = null;
        for (var row : reply.rows("stations")) {
            String code = str(row,"code"), station = str(row,"name");
            var local = directory.stations().get(code);
            if (local == null || !node.cityId.equals(local.cityId()) || lock != null && !lock.equals(code)
                    || !station.equals(local.station().stopName())) continue;
            if (station.equals(name)) preferred = code;
            names.put(code, station);
        }
        if (names.isEmpty() || names.values().stream().distinct().count() != names.size())
            throw new Failure("SELECT_STATION");
        return new End(preferred == null ? names.keySet().iterator().next() : preferred, names, reply.stamp());
    }

    @PostMapping("/direct")
    Result direct(@RequestBody Request request) {
        var directory = catalog.load(datasets.resolveActive().row());
        check(request.nodes != null && request.nodes.size() == 2);
        return search(directory, request, request.validate(directory), true);
    }

    Result search(CityCatalog.Snapshot directory, Request request, LocalDate day, boolean first) {
        List<Stamp> sources = new ArrayList<>();
        List<LocalDate> dates = new ArrayList<>();
        try {
            var calendar = api.get("calendar",Map.of("timezone","Asia/Shanghai"));
            sources.add(calendar.stamp());
            for (var date : calendar.rows("booking_dates")) dates.add(LocalDate.parse(str(date,"date")));
            if (dates.isEmpty() || !LocalDate.now(ZONE).toString().equals(str(calendar.data(),"date")))
                throw new Failure("CALENDAR");
            if (!dates.contains(day)) return new Result("PENDING_DATE",day,List.of(),"OUTSIDE_WINDOW",dates,sources);
            var from = end(directory,request.nodes.get(0),true);
            var to = end(directory,request.nodes.get(1),false);
            sources.addAll(List.of(from.source,to.source));
            var tickets = query("tickets",day,from.query,to.query);
            sources.add(tickets.stamp());
            List<Train> trains = new ArrayList<>();
            Map<List<String>,Reply> prices = new HashMap<>();
            int invalid = 0;
            for (var row : tickets.rows("trains")) {
                String a = str(row,"from_station_code"), b = str(row,"to_station_code");
                if (!str(row,"from_station").equals(from.names.get(a))
                        || !str(row,"to_station").equals(to.names.get(b))) continue;
                Train train = parse(day,row,tickets.stamp(),null,null,request.seatType);
                if (train == null) { invalid++; continue; }
                if (!request.accepts(train,first)) continue;
                var key = List.of(a,b);
                String error = null;
                if (!prices.containsKey(key) && prices.size()<10) {
                    try {
                        var price = query("price",day,a,b);
                        price.rows("trains");
                        prices.put(key,price);
                        sources.add(price.stamp());
                    } catch (Failure e) { prices.put(key,null); error = e.getMessage(); }
                }
                var price = prices.get(key);
                if (price != null && ambiguous(row,tickets.rows("trains"),price.rows("trains"))) price = null;
                trains.add(parse(day,row,tickets.stamp(),price,error,request.seatType));
            }
            if (expired(tickets,OffsetDateTime.now(ZONE))) throw new Failure("EXPIRED");
            trains.sort(Comparator.comparing(Train::departureAt));
            String status = !trains.isEmpty() ? "MATCHED" : invalid > 0 ? "UPSTREAM_ERROR" : "NO_MATCH";
            return new Result(status,day,trains,invalid > 0 ? "UNVERIFIED_INSTANCE" : null,dates,sources);
        } catch (Failure | DateTimeException e) {
            return new Result("UPSTREAM_ERROR",day,List.of(),e instanceof Failure ? e.getMessage() : "CALENDAR",dates,sources);
        }
    }

    Reply query(String type, LocalDate day, String a, String b) {
        var reply = api.get(type,Map.of("from",a,"to",b,"date",day.toString()));
        if (!day.toString().equals(str(reply.data(),"date")) || !a.equals(str(reply.data(),"from_code"))
                || !b.equals(str(reply.data(),"to_code"))) throw new Failure("MISMATCH");
        return reply;
    }

    static String str(JsonNode row, String key) { return row.path(key).asText(""); }

    static boolean ambiguous(JsonNode row, JsonNode tickets, JsonNode quotes) {
        for (var price : quotes) {
            if (!matches(row,price)) continue;
            int count = 0;
            for (var candidate : tickets) if (matches(candidate,price) && ++count > 1) return true;
        }
        return false;
    }

    static boolean matches(JsonNode row, JsonNode p) {
        return List.of("train_code","from_station","to_station","start_time","arrive_time")
                .stream().allMatch(k -> str(row,k).equals(str(p,k)))
                && List.of("train_no","from_station_code","to_station_code","duration")
                .stream().allMatch(k -> !p.has(k) || str(row,k).equals(str(p,k)));
    }

    static Train parse(LocalDate date, JsonNode row, Stamp stamp, Reply quote, String error, String seat) {
        String code = str(row,"train_code"), no = str(row,"train_no");
        String duration = str(row,"duration");
        if (no.isBlank() || code.isBlank() || !duration.matches("[0-9]{1,3}:[0-5][0-9]")) return null;
        OffsetDateTime start, end;
        try {
            start = date.atTime(LocalTime.parse(str(row,"start_time"))).atZone(ZONE).toOffsetDateTime();
            String[] hm = duration.split(":");
            end = start.plusHours(Integer.parseInt(hm[0])).plusMinutes(Integer.parseInt(hm[1]));
            if (!end.isAfter(start) || !end.toLocalTime().equals(LocalTime.parse(str(row,"arrive_time")))) return null;
        } catch (DateTimeException e) { return null; }
        var matches = quote == null ? List.<JsonNode>of() : StreamSupport.stream(quote.rows("trains").spliterator(),false)
                .filter(p -> matches(row,p)).toList();
        JsonNode prices = matches.size()==1 ? matches.get(0).path("prices") : null;
        var seats = row.path("seats");
        Set<String> types = new LinkedHashSet<>();
        seats.fieldNames().forEachRemaining(types::add);
        if (prices != null) prices.fieldNames().forEachRemaining(types::add);
        if (seat != null) types.add(seat);
        var list = types.stream().map(t -> {
            String value = str(seats,t);
            Integer count = value.matches("[1-9][0-9]{0,8}") ? Integer.valueOf(value) : null;
            String state = count != null ? "COUNT" : "有".equals(value) ? "AVAILABLE" :
                    "无".equals(value) || "0".equals(value) ? "NONE" : "UNKNOWN";
            String money = prices == null ? "" : str(prices,t).replaceFirst("元$","");
            return new Seat(t,state,count,money.matches("[0-9]+([.][0-9]{1,2})?")
                    ? new BigDecimal(money).setScale(2).toPlainString() : null);
        }).toList();
        return new Train(code,no,str(row,"from_station_code"),str(row,"to_station_code"),
                str(row,"from_station"),str(row,"to_station"),start,end,
                row.path("can_web_buy").isBoolean() ? row.get("can_web_buy").booleanValue() : null,
                list,stamp,quote == null ? null : quote.stamp(),prices == null ?
                (error == null ? "PRICE_UNKNOWN" : error) : null);
    }
}
