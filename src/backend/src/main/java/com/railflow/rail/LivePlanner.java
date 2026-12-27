package com.railflow.rail;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;
import static com.railflow.rail.LiveDirect.*;

@RestController
@Profile("web")
class LivePlanner {
    private final LiveDirect direct;
    LivePlanner(LiveDirect direct) { this.direct = direct; }

    record Leg(int index, LocalDate travelDate, List<Train> trains, List<Connection> connections, boolean reached) {}
    record Connection(long waitSeconds, int crossSeconds) {}
    record Path(List<Leg> legs, String status, LocalDate nextDate, String reason) {
        int changes() { return legs.stream().mapToInt(l -> l.trains.size()-1).sum(); }
        boolean complete() { return "MATCHED".equals(status); }
        Path prepend(Leg leg) {
            var all = new ArrayList<Leg>();
            all.add(leg);
            all.addAll(legs);
            return new Path(all,status,nextDate,reason);
        }
        boolean beats(Path other) {
            if (complete()!=other.complete()) return complete();
            long reached = legs.stream().filter(Leg::reached).count();
            long previous = other.legs.stream().filter(Leg::reached).count();
            if (reached!=previous) return reached>previous;
            if (legs.size()!=other.legs.size()) return legs.size()>other.legs.size();
            if (!complete() && reached<legs.size()) {
                int prefix = legs.get(legs.size()-1).trains.size();
                int oldPrefix = other.legs.get(legs.size()-1).trains.size();
                if (prefix!=oldPrefix) return prefix>oldPrefix;
            }
            return changes()<other.changes();
        }
    }
    record Plan(String status, LocalDate nextDate, String reason, List<Leg> legs, List<Train> trains,
                int transfers, String knownSubtotal, String total, int missingPrices,
                List<String> limitations, List<LiveRail.Stamp> sources, List<LocalDate> bookingDates) {}

    @PostMapping("/api/live/plans")
    Plan plan(@RequestBody Request request) {
        return choices(request,false).get(0);
    }

    List<Plan> choices(Request request, boolean compare) {
        return choices(request, compare, direct.datasets.resolveActive(), false);
    }

    // Agent cards retain schedule/price evidence after ticket expiry and deduplicate before applying their own cap.
    List<Plan> choices(Request request, boolean compare, DatasetResolver.Resolved dataset, boolean history) {
        var directory = direct.catalog.load(dataset.row());
        var day = request.validate(directory);
        var search = new Search(request,directory,CrossStationTransfers.load(dataset,directory));
        search.compare = compare;
        var best = search.solve(0,day);
        var now = OffsetDateTime.now(LiveRail.ZONE);
        for (var leg : best.legs) {
            if (!history && leg.trains.stream().anyMatch(t -> !t.tickets().queriedAt().plusSeconds(30).isAfter(now)
                    || !t.tickets().queriedAt().toLocalDate().equals(now.toLocalDate()))) {
                best = new Path(best.legs.subList(0,leg.index),"UPSTREAM_ERROR",leg.travelDate,"EXPIRED");
                break;
            }
        }
        List<Plan> results = new ArrayList<>();
        results.add(summarize(best,request.seatType(),search.limits,search.sources,search.dates));
        if (!compare || !best.complete()) return results;
        // Reuse verified options from this search. A replacement must preserve the next boarding day.
        for (var leg : best.legs) {
            var step = new Step(leg.index,leg.travelDate);
            for (var suffix : search.transfers.getOrDefault(step,List.of())) {
                var legs = new ArrayList<>(best.legs.subList(0,leg.index));
                legs.addAll(suffix.legs);
                if (results.stream().anyMatch(p -> p.legs.equals(legs)) || !history && legs.stream().flatMap(l -> l.trains.stream())
                        .anyMatch(t -> !t.tickets().queriedAt().plusSeconds(30).isAfter(now))) continue;
                results.add(summarize(new Path(legs,"MATCHED",null,null),request.seatType(),search.limits,search.sources,search.dates));
                if (!history && results.size()==4) return results;
            }
            if (leg.trains.size()!=1) continue;
            var chosen = leg.trains.get(0);
            for (var other : search.directOptions.getOrDefault(new Step(leg.index,leg.travelDate),List.of())) {
                if (other.equals(chosen) || !history && !other.tickets().queriedAt().plusSeconds(30).isAfter(now)) continue;
                if (leg.index+1<best.legs.size() && !other.arrivalAt().toLocalDate().equals(chosen.arrivalAt().toLocalDate())) continue;
                var legs = new ArrayList<>(best.legs);
                legs.set(leg.index,new Leg(leg.index,leg.travelDate,List.of(other),List.of(),true));
                results.add(summarize(new Path(legs,"MATCHED",null,null),request.seatType(),search.limits,search.sources,search.dates));
                if (!history && best.legs.size()>1 && results.size()==4) return results;
            }
        }
        return results;
    }

    static Plan summarize(Path path, String seat, Set<String> limits, Set<LiveRail.Stamp> sources) {
        return summarize(path,seat,limits,sources,List.of());
    }

    static Plan summarize(Path path, String seat, Set<String> limits, Set<LiveRail.Stamp> sources,
                          List<LocalDate> dates) {
        var trains = path.legs.stream().flatMap(l -> l.trains.stream()).toList();
        BigDecimal sum = BigDecimal.ZERO;
        int missing = 0;
        for (var t : trains) {
            var price = t.seats().stream().filter(s -> s.seatType().equals(seat))
                    .map(Seat::publishedPrice).filter(Objects::nonNull).findFirst();
            if (price.isEmpty()) missing++;
            else sum = sum.add(new BigDecimal(price.get()));
        }
        String subtotal = missing==trains.size() ? null : sum.setScale(2).toPlainString();
        return new Plan(path.status,path.nextDate,path.reason,path.legs,trains,path.changes(),subtotal,
                path.complete() && missing==0 ? subtotal : null,missing,List.copyOf(limits),List.copyOf(sources),List.copyOf(dates));
    }

    static LocalDate onwards(Train train, Integer days) {
        return train.arrivalAt().toLocalDate().plusDays(days==null ? 1 : days);
    }

    static boolean waitMatches(String label, long seconds) {
        if (label.matches("[0-9]{1,3}:[0-5][0-9]")) {
            var parts = label.split(":");
            return seconds == Integer.parseInt(parts[0])*3600L + Integer.parseInt(parts[1])*60L;
        }
        var m = java.util.regex.Pattern.compile("(?:(\\d{1,3})小时)?(?:(\\d{1,3})分钟)?").matcher(label);
        return !label.isEmpty() && m.matches() && seconds == (m.group(1)==null ? 0 : Integer.parseInt(m.group(1))*3600L)
                + (m.group(2)==null ? 0 : Integer.parseInt(m.group(2))*60L);
    }

    static boolean connects(long seconds, int minutes, Integer cross) {
        return cross!=null && seconds>=minutes*60L+cross;
    }

    record Step(int index, LocalDate day) {}
    class Search {
        final Request input;
        final CityCatalog.Snapshot directory;
        final Map<String,Map<String,Integer>> links;
        boolean compare;
        List<LocalDate> dates = List.of();
        final Map<Step,List<Path>> transfers = new HashMap<>();
        final Map<Step,List<Train>> directOptions = new HashMap<>();
        final Map<Step,Path> memo = new HashMap<>();
        final Set<String> limits = new LinkedHashSet<>();
        final Set<LiveRail.Stamp> sources = new LinkedHashSet<>();
        final long deadline = System.nanoTime()+Duration.ofSeconds(22).toNanos();

        Search(Request input, CityCatalog.Snapshot directory, Map<String,Map<String,Integer>> links) {
            this.input = input;
            this.directory = directory;
            this.links = links;
            limits.add("仅比较本次核实的站对与上游换乘候选");
        }

        Result query(Node a, Node b, LocalDate day, boolean first) {
            if (System.nanoTime()>deadline)
                return new Result("UPSTREAM_ERROR",day,List.of(),"SEARCH_TIMEOUT",List.of(),List.of());
            var result = direct.search(directory,new Request(day.toString(),List.of(a,b),input.seatType(),
                    input.availableOnly(),input.minimumTransferMinutes(),input.earliest(),input.latest()),day,first);
            if (dates.isEmpty()) dates = result.bookingDates();
            sources.addAll(result.sources());
            if (result.reason()!=null) limits.add(result.reason());
            return result;
        }

        Path solve(int index, LocalDate day) {
            var step = new Step(index,day);
            if (memo.containsKey(step)) return memo.get(step);
            var a = input.nodes().get(index);
            var b = input.nodes().get(index+1);
            var directResult = query(a,b,day,index==0);
            directOptions.put(step,directResult.trains());
            Path best = new Path(List.of(),directResult.status(),day,directResult.reason());
            if (!directResult.trains().isEmpty()) {
                best = new Path(List.of(),"NO_MATCH",day,null);
                for (var train : directResult.trains()) {
                    var path = extend(new Leg(index,day,List.of(train),List.of(),true),b);
                    if (path.beats(best)) best = path;
                    if (best.complete() && best.changes()==0) break;
                }
            }
            if ((!best.complete() || best.changes()>1) && !Set.of("UPSTREAM_ERROR","PENDING_DATE").contains(directResult.status())
                    && System.nanoTime()<deadline) best = alternatives(index,day,a,b,best);
            memo.put(step,best);
            return best;
        }

        Path extend(Leg leg, Node destination) {
            if (leg.index+2==input.nodes().size()) return new Path(List.of(leg),"MATCHED",null,null);
            var last = leg.trains.get(leg.trains.size()-1);
            return solve(leg.index+1,onwards(last,destination.stayDays())).prepend(leg);
        }

        Node middle(String name, boolean arrival) {
            var matches = directory.stations().values().stream().filter(s -> s.station().stopName().equals(name)).toList();
            if (matches.size()!=1) return null;
            var station = matches.get(0);
            String id = station.station().stopId();
            return new Node(station.cityId(),arrival ? id : null,arrival ? null : id,null);
        }

        Train verify(Result result, JsonNode row) {
            var matches = result.trains().stream().filter(t -> t.trainCode().equals(str(row,"train_code"))
                    && t.from().equals(str(row,"from_station")) && t.to().equals(str(row,"to_station"))
                    && t.departureAt().toLocalTime().toString().equals(str(row,"start_time"))
                    && t.arrivalAt().toLocalTime().toString().equals(str(row,"arrive_time"))
                    && (!row.has("train_no") || t.trainNo().equals(str(row,"train_no")))).toList();
            return matches.size()==1 ? matches.get(0) : null;
        }

        Path alternatives(int index, LocalDate day, Node a, Node b, Path best) {
            try {
                var reply = direct.query("transfer",day,direct.end(directory,a,true).query(),
                        direct.end(directory,b,false).query());
                sources.add(reply.stamp());
                for (var proposal : reply.rows("transfers")) {
                    if (System.nanoTime()>deadline) throw new LiveRail.Failure("SEARCH_TIMEOUT");
                    var segments = proposal.path("segments");
                    if (!segments.isArray() || segments.size()<2) { limits.add("UNVERIFIED_TRANSFER"); continue; }
                    var path = checkProposal(index,day,a,b,proposal,segments);
                    if (path.beats(best) || best.legs.isEmpty() && "NO_MATCH".equals(best.status)) best = path;
                    if (compare && path.complete()) {
                        var verified = transfers.computeIfAbsent(new Step(index,day),k -> new ArrayList<>());
                        if (!verified.contains(path)) verified.add(path);
                        if (verified.size()>=4 && best.changes()==1) break;
                    } else if (!compare && best.complete() && best.changes()==1) break;
                }
            } catch (LiveRail.Failure e) {
                limits.add(e.getMessage());
                if (best.legs.isEmpty()) return new Path(List.of(),"UPSTREAM_ERROR",day,e.getMessage());
            }
            return best;
        }

        Path checkProposal(int index, LocalDate day, Node a, Node b, JsonNode proposal, JsonNode segments) {
            List<Train> verified = new ArrayList<>();
            List<Connection> connections = new ArrayList<>();
            LocalDate board = day;
            String status = "CONNECTION_FAILED", reason = null;
            for (int i=0;i<segments.size();i++) {
                var row = segments.get(i);
                var from = i==0 ? a : middle(str(row,"from_station"),false);
                var to = i+1==segments.size() ? b : middle(str(row,"to_station"),true);
                if (from==null || to==null) { reason="SELECT_STATION"; break; }
                Train previous = i==0 ? null : verified.get(i-1);
                if (previous!=null) {
                    board = previous.arrivalAt().toLocalDate();
                    if (str(row,"start_time").compareTo(previous.arrivalAt().toLocalTime().toString())<0)
                        board = board.plusDays(1);
                }
                var options = query(from,to,board,index==0 && i==0);
                if ("UPSTREAM_ERROR".equals(options.status()) || "PENDING_DATE".equals(options.status())) {
                    status = options.status();
                    reason = options.reason();
                    break;
                }
                var current = verify(options,row);
                if (current==null) { reason="UNVERIFIED_TRAIN"; break; }
                if (previous!=null) {
                    if (previous.trainNo().equals(current.trainNo())) {
                        // Through rides are verified by the direct query. Split quotes alone
                        // cannot prove that a service continues on the same operating day.
                        reason="UNVERIFIED_INSTANCE";
                        break;
                    }
                    var arrival = directory.stations().get(previous.toCode());
                    var departure = directory.stations().get(current.fromCode());
                    if (!arrival.cityId().equals(departure.cityId())) { reason="CITY_MISMATCH"; break; }
                    boolean same = arrival.stationGroupId().equals(departure.stationGroupId());
                    Integer cross = same ? Integer.valueOf(0)
                            : links.getOrDefault(previous.toCode(),Map.of()).get(current.fromCode());
                    long gap = Duration.between(previous.arrivalAt(),current.departureAt()).getSeconds();
                    String wait = str(segments.size()==2 ? proposal : row,"wait_time");
                    if (!wait.isEmpty() && !waitMatches(wait,gap)) { reason="WAIT_MISMATCH"; break; }
                    if (!connects(gap,input.minimumTransferMinutes()==null ? 30 : input.minimumTransferMinutes(),cross)) {
                        reason="INSUFFICIENT_CONNECTION";
                        break;
                    }
                    connections.add(new Connection(gap,cross));
                }
                verified.add(current);
            }
            var leg = new Leg(index,day,verified,connections,verified.size()==segments.size());
            if (verified.size()==segments.size()) return extend(leg,b);
            if (reason!=null) limits.add(reason);
            return new Path(verified.isEmpty() ? List.of() : List.of(leg),status,board,reason);
        }
    }
}
