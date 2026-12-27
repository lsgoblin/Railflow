package com.railflow.agent;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import com.railflow.common.*;
import java.io.IOException;
import java.time.*;
import java.text.Normalizer;
import java.util.regex.Pattern;
import java.util.*;

/** Pi owns meaning. The server applies typed deltas to one trip and records their source. */
final class TripMemory {
    static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final Set<String> FIELDS = Set.of("origin","destination","travelDate","via","fromStation","toStation",
            "earliest","latest","seatType","availableOnly","minimumTransferMinutes","pricePreference","timePreference",
            "goal","pending","constraints","confirmed","budget");
    final ObjectNode state;
    private final long seq;
    private final ObjectNode trips;

    TripMemory(ObjectMapper json, String stored, long seq) throws IOException {
        state = (ObjectNode)json.readTree(stored);
        trips = state.withObject("/trips");
        this.seq = seq;
    }

    private static void require(boolean valid) {
        if (!valid) throw new ApiException(ErrorCode.AI_INVALID_RESPONSE);
    }
    private static void text(JsonNode v, int limit) {
        require(v.isTextual() && !v.asText().isBlank() && v.asText().length()<=limit
                && v.asText().codePoints().noneMatch(Character::isISOControl));
    }
    private static void place(JsonNode v) {
        text(v,64);
        require(v.asText().matches("[\\p{IsHan}A-Za-z·-]+") && conditionText(v.asText()));
    }
    private static final Pattern CLAIM = Pattern.compile("[\\p{N}¥￥$折{}<>]|[零〇一二三四五六七八九十百千万两半]+(?:点|时|分|秒|席|趟|班|座|列|块|角|张|元)|"
            + "有票|无票|票量|票源|库存|充足|富余|[售卖抢订]光|售罄|余量|有座|售完|可购|可买|停运|开行|准点|全网|最[早晚快慢低高省划便]|更[省快早低便贵]|已[经保修写预购]|还剩|空位|订满|售出|余下|仅剩|比.+(?:便宜|省钱|划算|低|贵|快)");
    // A question may ask for passenger preferences, not qualify a specific train or a ranked option.
    static boolean safeText(String value) {
        String compact=Normalizer.normalize(value,Normalizer.Form.NFKC).replaceAll("[\\s\\p{Z}\\p{Cf}]","");
        return !compact.isEmpty() && !CLAIM.matcher(compact).find();
    }

    private static boolean conditionText(String text) {
        // Inventory and relative rankings have typed channels. They never belong in a free-text condition.
        return safeText(text) && !text.matches(".*(?:票|售|这班|这趟|方案|划算).*" );
    }
    private static void positive(JsonNode v) {
        require(v.isIntegralNumber() && v.canConvertToInt() && v.intValue()>0);
    }
    private static void validate(String key, JsonNode v) {
        switch (key) {
            case "travelDate" -> require(Params.requireIsoDate(v.textValue(),key).toString().equals(v.textValue()));
            case "earliest", "latest" -> require(v.asText().matches("([01][0-9]|2[0-3]):[0-5][0-9]"));
            case "availableOnly" -> require(v.isBoolean());
            case "minimumTransferMinutes" -> positive(v);
            case "budget" -> require(v.isTextual() && v.asText().matches("[0-9]{1,8}\\.[0-9]{2}"));
            case "via" -> {
                require(v.isArray() && !v.isEmpty() && v.size()<=4);
                for (var stop:v) {
                    place(stop.path("city"));
                    positive(stop.path("stayDays"));
                    require(stop.path("stayDays").intValue()<=1000000);
                    stop.fields().forEachRemaining(e -> {
                        switch(e.getKey()) {
                            case "city", "stayDays" -> {}
                            case "arrivalStation", "departureStation" -> place(e.getValue());
                            default -> require(false);
                        }
                    });
                }
            }
            case "origin", "destination", "fromStation", "toStation" -> place(v);
            default -> {
                text(v,key.equals("seatType") ? 16 : 160);
                require(conditionText(v.asText()));
            }
        }
    }

    ObjectNode current() { return (ObjectNode)trips.path(state.path("current").asText()).path("conditions").deepCopy(); }
    JsonNode trip() { return trips.path(state.path("current").asText()); }

    void apply(JsonNode answer) {
        String id = state.path("current").asText("1");
        if (answer.has("trip")) {
            var target = answer.get("trip");
            if ("new".equals(target.textValue())) id = String.valueOf(trips.size()+1);
            else {
                positive(target);
                id = target.asText();
                require(trips.has(id) || trips.isEmpty() && "1".equals(id));
            }
        }
        require(trips.has(id) || trips.size()<20);
        state.put("current",Integer.parseInt(id));
        var trip = trips.withObject("/"+id);
        var fields = trip.withObject("/conditions");
        var sources = trip.withObject("/source");
        var removed = trip.withObject("/revoked");
        if (answer.has("changes")) {
            JsonNode patch = answer.get("changes");
            require(patch.isObject());
            patch.fields().forEachRemaining(e -> {
                var key=e.getKey(); var value=e.getValue();
                require(FIELDS.contains(key));
                if (value.isNull()) {
                    if (fields.has(key)) {
                        removed.putObject(key).put("seq",seq).set("was",fields.remove(key));
                        sources.remove(key);
                    }
                } else {
                    validate(key,value);
                    if (!value.equals(fields.get(key))) sources.put(key,seq);
                    fields.set(key,value);
                    removed.remove(key);
                }
            });
        }
        require(fields.path("earliest").asText("").compareTo(fields.path("latest").asText("23:59"))<=0);
        trip.put("revision",seq);
    }

    // Only server-selected rows enter this compact, ordered index. Never copy ticket availability to the prompt.
    void remember(ObjectNode result) {
        if (!"MATCHED".equals(result.path("status").textValue()) || result.path("candidates").isEmpty()) return;
        var trip = (ObjectNode)trip();
        if (trip.has("last")) trip.set("previous",trip.remove("last"));
        trip.remove("focus");
        var batch = trip.putObject("last").put("seq",seq).put("datasetVersion",result.path("datasetVersion").asText());
        if (result.has("query")) batch.set("query",result.get("query"));
        var order = batch.putArray("options");
        for (var candidate:result.path("candidates")) {
            var option = order.addObject().put("id",candidate.path("id").asText());
            var legs = option.putArray("segments");
            for (var t:candidate.path("plan").path("trains")) {
                var segment = legs.addObject();
                for (String k:List.of("trainCode","from","to","departureAt","arrivalAt")) segment.set(k,t.path(k));
            }
            option.set("fares",candidate.path("fares"));
        }
        result.put("batch",seq);
    }

    private JsonNode options(JsonNode ref) {
        require(ref.isObject() && ref.size()==2);
        positive(ref.path("number"));
        for (String key:List.of("last","previous")) {
            var batch=trip().path(key);
            if (!batch.isObject() || !ref.path("batch").isIntegralNumber() || !ref.get("batch").canConvertToLong()
                    || ref.get("batch").longValue()!=batch.path("seq").longValue()) continue;
            return batch.path("options");
        }
        throw new ApiException(ErrorCode.AI_INVALID_RESPONSE);
    }

    int optionCount(JsonNode ref) { return options(ref).size(); }

    JsonNode focus(JsonNode ref) {
        var option=options(ref).path(ref.path("number").intValue()-1);
        require(option.isObject());
        ((ObjectNode)trip()).set("focus",ref);
        return option;
    }

    ObjectNode input(ObjectMapper json, ChatHistory.Round round) {
        var date = Instant.ofEpochMilli(round.user().sentAt()).atZone(ZONE).toLocalDate();
        var input=json.createObjectNode().put("today",date.toString()).put("message",round.user().message());
        var active=trip();
        if (!active.isMissingNode()) {
            input.set("current",state.get("current"));
            var summary=(ObjectNode)active.deepCopy();
            var day=summary.at("/conditions/travelDate");
            if (day.isTextual() && LocalDate.parse(day.asText()).isBefore(date)) summary.put("pastDate",true);
            for (String key:List.of("last","previous")) {
                var batch=summary.path(key);
                if (batch.isMissingNode()) continue;
                var options=batch.path("options");
                for (var option:options) {
                    var node=(ObjectNode)option;
                    if (key.equals("previous") || node.toString().length()>1600) node.remove("fares");
                    if (node.toString().length()>1600) node.remove("segments");
                }
            }
            input.set("task",summary);
        }
        var others=input.putArray("otherTrips");
        trips.fields().forEachRemaining(e -> {
            if (e.getValue()==active) return;
            var info=others.addObject().put("trip",Integer.parseInt(e.getKey()));
            var fields=e.getValue().path("conditions");
            for (String k:List.of("origin","destination","travelDate")) if (fields.has(k)) info.set(k,fields.get(k));
        });
        var history=input.putArray("history");
        int remaining=1800;
        for (var m:round.recent()) {
            if (!m.outcome().equals("result") || history.size()==4) continue;
            if ((remaining-=m.message().length()+m.reply().length())<0) break;
            history.insertObject(0).put("seq",m.seq()).put("message",m.message()).put("reply",m.reply());
        }
        return input;
    }
}
