package com.railflow.agent;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import com.railflow.common.*;
import java.io.IOException;
import java.time.*;
import java.util.*;
import java.util.regex.Pattern;

/** Pi owns meaning. The server applies typed deltas to one trip and records their source. */
final class TripMemory {
    static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final Set<String> FIELDS = Set.of("origin","destination","travelDate","via","fromStation","toStation",
            "earliest","latest","seatType","availableOnly","minimumTransferMinutes","pricePreference","timePreference",
            "goal","pending","constraints","confirmed","budget");
    final ObjectNode state;
    private final long seq;
    private final ObjectNode trips;
    private boolean revised;
    private JsonNode priorFocus;
    private ObjectNode switchedContext;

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
    private static boolean conditionText(String text) {
        // Inventory and relative rankings have typed channels. They never belong in a free-text condition.
        return AgentResult.safeText(text) && !text.matches(".*(?:票|售|这班|这趟|方案|划算).*" );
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
            case "pricePreference", "timePreference" -> {
                // A traveller's quotation is not evidence about a train. Never render it as a fact.
                text(v,100);
                require(!v.asText().matches(".*[{}<>\\p{Cf}].*"));
            }
            default -> {
                text(v,key.equals("seatType") ? 16 : 160);
                require(conditionText(v.asText()));
            }
        }
    }

    ObjectNode current() { return (ObjectNode)trips.path(state.path("current").asText()).path("conditions").deepCopy(); }
    JsonNode trip() { return trips.path(state.path("current").asText()); }
    JsonNode priorFocus() { return priorFocus; }

    // Match the whole token before checking a quotation: 9号 is not evidence inside 29号.
    private static final Pattern DATE=Pattern.compile("(?<![0-9年月-])(?:([0-9]{4}-[0-9]{2}-[0-9]{2})(?![0-9])|"
            + "(?<!停)(?<!停留)(?:(?:([0-9]{4})年)?([0-9]{1,2})月)?([0-9]{1,2})[日号](?!游|车|线)|(大后天|今天|明天|后天))");

    private static String dateText(JsonNode row) {
        return row.path("message").asText().replaceAll("(停留|停)[\\s\\p{Z}]+", "$1");
    }

    private static JsonNode dateSource(JsonNode input) {
        if (DATE.matcher(dateText(input)).find()) return input;
        var history=input.path("history");
        for (int i=history.size()-1;i>=0;i--) {
            var row=history.get(i);
            if (!row.has("uncommitted")) break;
            if (DATE.matcher(dateText(row)).find()) return row;
        }
        return null;
    }

    static boolean hasDateSource(JsonNode input) {
        return input.at("/task/conditions/travelDate").isTextual() || dateSource(input)!=null;
    }

    static boolean dateSupported(JsonNode input,JsonNode day,JsonNode quote) {
        if (input==null || !day.isTextual()) return false;
        var source=dateSource(input);
        return source==null ? day.equals(input.at("/task/conditions/travelDate"))
                : datesMatch(source,Params.requireIsoDate(day.textValue(),"travelDate"),quote);
    }

    private static boolean datesMatch(JsonNode row,LocalDate date,JsonNode quote) {
        var base=LocalDate.parse(row.path("today").asText());
        var matcher=DATE.matcher(dateText(row));
        while (matcher.find()) {
            if (quote!=null && !matcher.group().equals(quote.textValue())) continue;
            if (matcher.group(1)!=null) return date.toString().equals(matcher.group());
            if (matcher.group(5)!=null)
                return base.plusDays(List.of("今天","明天","后天","大后天").indexOf(matcher.group())).equals(date);
            int day=Integer.parseInt(matcher.group(4));
            var month=YearMonth.from(base);
            if (matcher.group(3)==null) {
                if (day<base.getDayOfMonth()) month=month.plusMonths(1);
            } else {
                int m=Integer.parseInt(matcher.group(3));
                if (m<1 || m>12) return false;
                month=month.withMonth(m);
                if (matcher.group(2)!=null) month=month.withYear(Integer.parseInt(matcher.group(2)));
                else if (month.isBefore(YearMonth.from(base)) || month.equals(YearMonth.from(base)) && day<base.getDayOfMonth())
                    month=month.plusYears(1);
            }
            return month.equals(YearMonth.from(date)) && day==date.getDayOfMonth();
        }
        return false;
    }

    // A selected, date-checked query can supply omitted initial fields. Never overwrite a conflicting
    // delta, relax an inherited constraint or promote a search default. checkSources still runs below.
    void bindQuery(ObjectNode answer,JsonNode batch,com.railflow.rail.AgentRailService rail) {
        if (answer.has("trip") || answer.has("changes") && !answer.path("changes").isObject()) return;
        var fields=trip().path("conditions");
        var patch=answer.withObject("/changes");
        var query=batch.path("query");
        var nodes=query.path("nodes");
        for (String key:List.of("nodes","query","receipt")) if (patch.has(key)) {
            JsonNode expected=key.equals("nodes") ? nodes : batch.path(key);
            if (!patch.remove(key).equals(expected)) throw new AgentRejection("receipt.echo");
        }
        if (patch.has("limit") && patch.path("limit").isIntegralNumber() && patch.get("limit").equals(batch.get("limit")))
            patch.remove("limit"); // display-only echo of the verified request
        for (String key:List.of("pricePreference","constraints"))
            if (batch.hasNonNull(key) && !patch.has(key)) patch.set(key,batch.get(key));
        for (String key:List.of("origin","destination")) {
            if (patch.has(key) || fields.has(key)) continue;
            var node=nodes.path(key.equals("origin") ? 0 : nodes.size()-1);
            patch.put(key,rail.cityName(node.path("cityId").asText(),batch.path("datasetVersion").asText()));
        }
        if (nodes.size()>2 && !fields.has("via") && !patch.has("via")) {
            var stops=patch.putArray("via");
            for (int i=1;i<nodes.size()-1;i++) {
                var stop=nodes.get(i);
                stops.addObject().put("city",rail.cityName(stop.path("cityId").asText(),batch.path("datasetVersion").asText()))
                        .put("stayDays",stop.path("stayDays").asInt(1));
            }
        }
        for (String key:List.of("travelDate","seatType","earliest","latest"))
            if (!fields.has(key) && !patch.has(key) && query.hasNonNull(key)) patch.set(key,query.get(key));
    }

    // A bare null may be schema padding. Only user-grounded removals can discard an active constraint.
    void prepare(ObjectNode input,ObjectNode answer) {
        var fields=trip().path("conditions");
        String message=input.path("message").asText();
        if (answer.has("trip") && !answer.get("trip").equals(input.path("current")) && !trips.isEmpty()) {
            var quote=answer.path("tripQuote");
            if (!quoted(message,quote) || !quote.asText().matches(".*(?:另|新开|新建|新行程|切回|切换|继续|那趟|那次|之前的|上一趟).*"))
                throw new AgentRejection("business.tripSource");
            fields=trips.path(answer.path("trip").asText()).path("conditions");
            switchedContext=input.objectNode();
            switchedContext.set("today",input.get("today"));
            switchedContext.set("message",input.get("message"));
            switchedContext.putObject("task").set("conditions",fields.deepCopy());
        }
        var clear=answer.path("clear");
        if (answer.has("clear") && (!clear.isObject() || !answer.path("changes").isObject())) throw new AgentRejection("model.clear");
        if (!(answer.get("changes") instanceof ObjectNode delta)) return;
        // Some decision responses split a quotation at commas. Never join across omitted words.
        var fragments=delta.path("constraints");
        if (fragments.isArray()) {
            if (fragments.isEmpty() || fragments.size()>8) throw new AgentRejection("model.condition.constraints");
            var parts=new StringJoiner("[，、,；;\\h]+");
            for (var fragment:fragments) {
                text(fragment,160);
                parts.add(Pattern.quote(fragment.textValue()));
            }
            var quote=Pattern.compile(parts.toString()).matcher(message);
            if (!quote.find()) throw new AgentRejection("business.source.constraints");
            delta.put("constraints",quote.group());
        }
        // An exact copy of a follow-up question establishes authorship, not a new fare preference.
        // Discard only this unsupported annotation; never infer a choice or a tool call from it.
        var preference=delta.path("pricePreference");
        if (quoted(message,preference) && !PRICE_EVIDENCE.matcher(preference.textValue()).find())
            delta.remove("pricePreference");
        // These are answer references, not persistent conditions. AgentResult still verifies every ID.
        for (String key:List.of("compareSeat","candidateIds","highlight","dateQuote")) if (delta.has(key)) {
            var value=delta.remove(key);
            if (answer.has(key) && !value.equals(answer.get(key))) throw new AgentRejection("model."+key);
            answer.set(key,value);
        }
        if (delta.path("via").isArray() && delta.path("via").isEmpty()) delta.putNull("via");
        clear.fields().forEachRemaining(e->{
            if (!delta.path(e.getKey()).isNull() || !quoted(message,e.getValue()) || NEGATED_REMOVAL.matcher(message).find()
                    || !e.getKey().equals("via") && !removal(e.getKey(),e.getValue().asText()))
                throw new AgentRejection("business.clearSource");
        });
        if (fields.has("via") && delta.has("via")) protectStops(fields.path("via"),delta,clear,message);
        for (var names=fields.fieldNames();names.hasNext();) {
            var k=names.next();
            if (!delta.path(k).isNull() || k.equals("pending") || clear.has(k)) continue;
            if (k.equals("destination") && delta.path("via").findValuesAsText("city").contains(fields.path(k).asText())) continue;
            if (k.equals("via")) continue; // protectStops checked each removed stop.
            delta.remove(k);
        }
        String pending=pendingKey(delta.has("pending") ? delta.get("pending") : fields.path("pending"));
        if (delta.hasNonNull(pending) || Set.of("origin","destination","travelDate").contains(pending) && fields.has(pending) && !delta.has(pending)) {
            if (delta.hasNonNull("pending") && answer.path("reply").asText().strip().matches("[^。！!?？]+[?？]"))
                throw new AgentRejection("model.answeredQuestion");
            delta.putNull("pending");
        }
    }

    static String pendingKey(JsonNode value) {
        return switch (value.asText("")) {
            case "目的地", "终点" -> "destination";
            case "出发地" -> "origin";
            case "出发日期" -> "travelDate";
            default -> value.asText("");
        };
    }

    private static final Pattern PRICE_EVIDENCE=Pattern.compile("价|钱|便宜|贵|实惠|划算|经济|开销|开支|成本|花费|费用|预算|最低|最省|[元块]|[¥￥]");
    private static boolean quoted(String message,JsonNode quote) {
        return quote.isTextual() && !quote.asText().isBlank() && quote.asText().length()<=100 && message.contains(quote.asText());
    }

    // These are evidence checks for a proposed deletion, never instructions to edit a trip.
    private static final Pattern NEGATED_REMOVAL=Pattern.compile("(?:不(?:要|能|用|想|许|必|该|再)?|别|无需|并非|禁止)\\s*(?:再|去)?(?:取消|去掉|移除|删除|撤销|跳过|不限|不经|不去|不再)");

    private static boolean removal(String key,String quote) {
        String subject=switch (key) {
            case "budget" -> "预算|上限|限价";
            case "pricePreference" -> "价格|省钱|便宜|低价";
            case "seatType" -> "席别|座位|座|卧";
            case "travelDate" -> "日期|出发日";
            case "earliest","latest","timePreference" -> "时段|时间|上午|下午|晚上|最早|最晚";
            case "minimumTransferMinutes" -> "换乘|中转";
            case "origin","fromStation" -> "起点|出发地|出发站";
            case "destination","toStation" -> "终点|目的地|到达站";
            case "availableOnly" -> "有票|余票";
            default -> "";
        };
        return !subject.isEmpty() && quote.matches(".*(?:取消|去掉|移除|删除|不再限制|不限|撤销)(?:原来的|之前的|对)?(?:"+subject+").*");
    }

    private static void protectStops(JsonNode old,ObjectNode delta,JsonNode clear,String message) {
        var via=delta.path("via");
        String evidence=NEGATED_REMOVAL.matcher(message).find() ? "" : clear.path("via").asText(message);
        for (var prior:old) {
            String city=prior.path("city").asText().replaceFirst("市$","");
            ObjectNode kept=null;
            for (var stop:via) if (stop instanceof ObjectNode node && city.equals(stop.path("city").asText().replaceFirst("市$",""))) kept=node;
            if (kept!=null) {
                for (String key:List.of("arrivalStation","departureStation"))
                    if (prior.has(key) && !kept.has(key)) kept.set(key,prior.get(key));
                continue;
            }
            if (Pattern.compile("(?:不(?:再)?(?:经[过由]?|途经|去|到|在)|取消(?:途经|经停)?|去掉|移除|跳过)"+Pattern.quote(city)).matcher(evidence).find()
                    || evidence.matches(".*(?:取消|去掉|移除)(?:所有|全部)?(?:停留|途经站|中途站)(?:了|安排)?[。！]?") && via.isNull()) continue;
            if (!via.isNull() || clear.has("via")) throw new AgentRejection("business.clearSource");
            delta.remove("via"); // Unsubstantiated null padding: preserve the entire constraint.
            return;
        }
    }

    private static final Pattern AMOUNT=Pattern.compile("(?:预算(?:上限|为|是|最多|不超过)?|[¥￥])\\s*([0-9]+(?:\\.[0-9]{1,2})?)(?![0-9.年月日号分点天个])|(?<![0-9.])([0-9]+(?:\\.[0-9]{1,2})?)\\s*(?:元|块)");
    private static final Pattern CLOCK=Pattern.compile("(?<![0-9])([01]?[0-9]|2[0-3])(?:[:：]([0-5][0-9])|点(?:([0-5]?[0-9])分?|(半))?)(?![0-9])");

    private static boolean supportsTime(String source,String key,String value) {
        var time=LocalTime.parse(value);
        var clock=CLOCK.matcher(source);
        boolean explicit=false;
        while (clock.find()) {
            explicit=true;
            int hour=Integer.parseInt(clock.group(1));
            if (hour<12 && source.substring(0,clock.start()).matches(".*(?:下午|晚上)\\s*")) hour+=12;
            int minute=clock.group(4)!=null ? 30 : Integer.parseInt(Objects.requireNonNullElse(clock.group(2),Objects.requireNonNullElse(clock.group(3),"0")));
            if (time.equals(LocalTime.of(hour,minute))) return true;
        }
        if (explicit) return false;
        boolean start=key.equals("earliest");
        return (source.contains("上午") || source.contains("早上")) && value.equals(start?"06:00":"11:59")
                || source.contains("下午") && value.equals(start?"12:00":"17:59")
                || source.contains("晚上") && value.equals(start?"18:00":"23:59");
    }

    // Look for evidence newest first. A newer statement about the same field cuts off older failures.
    private static String sourceFor(List<String> rows,String marker) {
        var pattern=Pattern.compile(marker);
        for (String row:rows) if (pattern.matcher(row).find()) return row;
        return rows.get(0);
    }

    void checkSources(ObjectNode input,ObjectNode answer,JsonNode batch) {
        if (switchedContext!=null) input=switchedContext;
        var patch=answer.path("changes");
        if (batch!=null && answer.has("dateQuote") && (!quoted(input.path("message").asText(),answer.get("dateQuote"))
                || !dateSupported(input,batch.at("/query/travelDate"),answer.get("dateQuote"))))
            throw new AgentRejection("business.dateSource");
        if (patch.hasNonNull("travelDate") && (batch==null || switchedContext!=null)
                && !dateSupported(input,patch.get("travelDate"),answer.get("dateQuote")))
            throw new AgentRejection("business.dateSource");
        var original=input.at("/task/conditions");
        var rows=new ArrayList<String>();
        rows.add(input.path("message").asText());
        var history=input.path("history");
        for (int i=history.size()-1;i>=0;i--) {
            var row=history.get(i);
            if (!row.has("uncommitted")) break;
            rows.add(row.path("message").asText());
        }
        String text=rows.get(0);
        for (String key:List.of("goal","constraints","confirmed","timePreference","pricePreference")) {
            if (!patch.hasNonNull(key) || patch.get(key).equals(original.path(key))) continue;
            String value=patch.get(key).asText();
            String evidence=key.equals("pricePreference") ? sourceFor(rows,PRICE_EVIDENCE.pattern()) : text;
            if (!evidence.contains(value) && !(key.equals("pricePreference") && Set.of("经济","低价","省钱").contains(value)
                    && evidence.matches("(?s).*(?:便宜|低价|省钱|经济).*"))) throw new AgentRejection("business.source."+key);
        }
        if (patch.hasNonNull("availableOnly") && !patch.get("availableOnly").equals(original.path("availableOnly"))
                && !text.matches("(?s).*(?:有票|余票|有座|能买|可买|可订).*")) throw new AgentRejection("business.source.availableOnly");
        if (patch.hasNonNull("minimumTransferMinutes") && !patch.get("minimumTransferMinutes").equals(original.path("minimumTransferMinutes"))
                && !Pattern.compile("(?:换乘|中转|换车)[^，。！？0-9]{0,12}"+patch.get("minimumTransferMinutes").asText()+"\\s*分钟?").matcher(text).find())
            throw new AgentRejection("business.source.minimumTransferMinutes");
        for (String key:List.of("origin","destination","fromStation","toStation","seatType")) {
            if (!patch.hasNonNull(key) || patch.get(key).equals(original.path(key))) continue;
            String value=patch.get(key).asText().replaceFirst("(?<=.)[市站]$","");
            var evidence=switch (key) {
                case "origin","fromStation" -> sourceFor(rows,"从|出发地|[\\p{IsHan}]出发|起点|始发|[\\p{IsHan}]{2,}[到去][\\p{IsHan}]{2,}");
                case "destination","toStation" -> sourceFor(rows,"去|到|终点|目的地|前往");
                default -> sourceFor(rows,"席|座|卧");
            };
            if (!evidence.contains(value) && !value.equals(original.path(key).asText().replaceFirst("(?<=.)[市站]$","")))
                throw new AgentRejection("business.source."+key);
        }
        String viaSource=sourceFor(rows,"经|途|停|留|待|中间");
        for (var stop:patch.path("via")) {
            JsonNode previous=null;
            for (var existing:original.path("via")) if (existing.path("city").equals(stop.path("city"))) previous=existing;
            if (stop.equals(previous)) continue;
            String city=stop.path("city").asText().replaceFirst("(?<=.)市$","");
            if (!viaSource.contains(city) && !original.path("destination").asText().replaceFirst("市$","").equals(city)
                    && previous==null)
                throw new AgentRejection("business.source.via");
            int days=stop.path("stayDays").asInt();
            String numeral=days<11 ? String.valueOf("零一二三四五六七八九十".charAt(days)) : "";
            boolean durationGiven=patch.path("via").size()==1 && Pattern.compile("(?:停留?|待|住|逗留)(?:上|满|个|足)?\\s*[0-9一二三四五六七八九十两]+(?:天|晚|日)").matcher(viaSource).find();
            if ((previous==null ? days!=1 || durationGiven : previous.path("stayDays").asInt()!=days)
                    && !Pattern.compile("(?<![0-9十月])(?:"+days+(numeral.isEmpty()?"":"|"+numeral)+(days==2?"|两":"")+")(?:天|晚|日)").matcher(viaSource).find())
                throw new AgentRejection("business.source.stayDays");
            for (String key:List.of("arrivalStation","departureStation"))
                if (stop.has(key) && (previous==null || !previous.path(key).equals(stop.path(key))) && !viaSource.contains(stop.path(key).asText().replaceFirst("站$","")))
                    throw new AgentRejection("business.source.station");
        }
        if (patch.hasNonNull("budget") && !patch.get("budget").equals(original.path("budget"))) {
            var amount=AMOUNT.matcher(sourceFor(rows,"预算|上限|最多|不超过|元|块|[¥￥]"));
            if (!amount.find() || new java.math.BigDecimal(Objects.requireNonNullElse(amount.group(1),amount.group(2)))
                    .compareTo(new java.math.BigDecimal(patch.get("budget").asText()))!=0 || amount.find())
                throw new AgentRejection("business.source.budget");
        }
        for (String key:List.of("earliest","latest")) {
            if (!patch.hasNonNull(key) || patch.get(key).equals(original.path(key))) continue;
            if (!supportsTime(sourceFor(rows,"点|[:：]|上午|下午|晚上|早上"),key,patch.path(key).asText()))
                throw new AgentRejection("business.source."+key);
        }
    }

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
                if (!FIELDS.contains(key)) {
                    // Only report the protocol category, never an arbitrary model-generated key or value.
                    String category=switch (key) {
                        case "limit","count","maxPlans","planCount","candidateLimit","optionCount" -> "count";
                        case "sort","sortBy","orderBy","ranking","preference" -> "ordering";
                        case "nodes","query","receipt","highlight","candidateIds","dateQuote" -> "envelope";
                        case "compare","comparison","comparePrice","comparePrices","seat","priceType" -> "comparison";
                        default -> "unknown";
                    };
                    throw new AgentRejection("model.unknownCondition."+category);
                }
                // Soft preferences change priorities, not the verified search conditions.
                if (!Set.of("pending","pricePreference","timePreference").contains(key)
                        && !value.equals(fields.path(key)) && (!value.isNull() || fields.has(key))) revised=true;
                if (value.isNull()) {
                    if (fields.has(key)) {
                        removed.putObject(key).put("seq",seq).set("was",fields.remove(key));
                        sources.remove(key);
                    }
                } else {
                    if (key.equals("pending") && !value.isTextual()) throw new AgentRejection("model.pendingType");
                    try { validate(key,value); }
                    catch (ApiException ex) { throw new AgentRejection("model.condition." + key); }
                    if (!value.equals(fields.get(key))) sources.put(key,seq);
                    fields.set(key,value);
                    removed.remove(key);
                }
            });
        }
        if (fields.path("earliest").asText("").compareTo(fields.path("latest").asText("23:59"))>0)
            throw new AgentRejection("business.timeWindow");
        if (revised && trip.has("last")) {
            priorFocus=trip.remove("focus");
            for (String slot:List.of("last","previous")) if (trip.get(slot) instanceof ObjectNode batch) batch.put("superseded",true);
        }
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
        if (result.has("compareSeat")) batch.set("compareSeat",result.get("compareSeat"));
        if (result.has("highlight")) batch.set("highlight",result.get("highlight"));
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

    JsonNode historyBatch(JsonNode ref) {
        require(ref.isObject() && ref.size()==2);
        positive(ref.path("number"));
        for (String key:List.of("last","previous")) {
            var batch=trip().path(key);
            if (!batch.isObject() || !ref.path("batch").isIntegralNumber() || !ref.get("batch").canConvertToLong()
                    || ref.get("batch").longValue()!=batch.path("seq").longValue()) continue;
            if (batch.path("superseded").asBoolean()) throw new AgentRejection("receipt.superseded");
            return batch;
        }
        throw new AgentRejection("receipt.historyBatch");
    }

    JsonNode options(JsonNode ref) { return historyBatch(ref).path("options"); }
    int optionCount(JsonNode ref) { return options(ref).size(); }

    JsonNode focus(JsonNode ref) {
        var option=options(ref).path(ref.path("number").intValue()-1);
        if (!option.isObject()) throw new AgentRejection("receipt.historyNumber");
        ((ObjectNode)trip()).set("focus",ref);
        return option;
    }

    static String departurePeriod(JsonNode train) {
        if (!train.hasNonNull("departureAt")) return "未知";
        int hour=OffsetDateTime.parse(train.get("departureAt").asText()).atZoneSameInstant(ZONE).getHour();
        return RailProse.period(hour);
    }

    ObjectNode input(ObjectMapper json, ChatHistory.Round round) {
        var date = Instant.ofEpochMilli(round.user().sentAt()).atZone(ZONE).toLocalDate();
        var input=json.createObjectNode().put("today",date.toString());
        var history=input.putArray("history");
        var active=trip();
        if (!active.isMissingNode()) {
            input.set("current",state.get("current"));
            var summary=(ObjectNode)active.deepCopy();
            var conditions=(ObjectNode)summary.remove("conditions");
            // The prior question is already in the dialogue; it is not a travel constraint.
            conditions.remove("pending");
            var day=conditions.path("travelDate");
            if (day.isTextual() && LocalDate.parse(day.asText()).isBefore(date)) summary.put("pastDate",true);
            for (String key:List.of("last","previous")) {
                var batch=summary.path(key);
                if (batch.isMissingNode()) continue;
                var focus=active.path("focus");
                if (focus.has("batch") && focus.path("batch").asLong()==batch.path("seq").asLong() && !batch.path("superseded").asBoolean()) {
                    var reference=summary.putObject("focusedPlan");
                    reference.set("query",batch.path("query"));
                    reference.set("segments",batch.path("options").path(focus.path("number").asInt()-1).path("segments"));
                    reference.put("departurePeriod",departurePeriod(reference.path("segments").path(0)));
                }
                if (batch.path("superseded").asBoolean()) {
                    summary.remove(key);
                    continue;
                }
                var options=batch.path("options");
                int position=0;
                for (var option:options) {
                    var node=(ObjectNode)option;
                    node.put("number",++position);
                    node.putObject("focus").put("batch",batch.path("seq").asLong()).put("number",position);
                    AgentResult.projectOption(node,node.path("segments"));
                }
                AgentResult.projectComparison((ObjectNode)batch,options);
            }
            summary.remove("revoked");
            if (summary.at("/last/query") instanceof ObjectNode query) {
                var request=query.deepCopy();
                if (summary.at("/last/compareSeat").isTextual()) request.set("compareSeat",summary.at("/last/compareSeat"));
                summary.set("recheckArgs",request);
            }
            summary.withObject("/source").remove("pending");
            summary.set("conditions",conditions);
            input.set("task",summary);
        }
        var others=input.putArray("otherTrips");
        trips.fields().forEachRemaining(e -> {
            if (e.getValue()==active) return;
            var info=others.addObject().put("trip",Integer.parseInt(e.getKey()));
            var fields=e.getValue().path("conditions");
            for (String k:List.of("origin","destination","travelDate")) if (fields.has(k)) info.set(k,fields.get(k));
        });
        int remaining=1800;
        for (var m:round.recent()) {
            if (history.size()==4) break;
            boolean success=m.outcome().equals("result");
            if (!success && !history.isEmpty() && !history.path(0).has("uncommitted")) break;
            if (!success && !Set.of("invalid_response","tool_arguments","tool_failure","call_budget","token_budget",
                    "model_timeout","time_budget","model_unavailable","model_busy").contains(m.outcome())) break;
            if ((remaining-=m.message().length()+(success ? m.reply().length() : 0))<0) break;
            var row=history.insertObject(0).put("seq",m.seq()).put("message",m.message());
            if (success) {
                // Old card contents in prose are neither fresh evidence nor an example for the wire protocol.
                String prose=m.reply().replaceAll("[^。！？\\n]*[0-9¥][^。！？\\n]*[。！？]?","").strip();
                // Keep landmarks and questions as context, not a full-length answer for the next turn to copy.
                if (prose.length()>90) {
                    var excerpts=row.putArray("replyExcerpts");
                    for (String part:prose.split("[。；！：\\n]+")) {
                        if (part.isBlank()) continue;
                        if (excerpts.size()==10) break;
                        var clauses=part.split("[，,]",-1);
                        excerpts.add(clauses.length>2 ? clauses[0]+"…"+clauses[clauses.length-1] : part);
                    }
                } else row.put("reply",prose);
                continue;
            }
            row.put("uncommitted",true).put("today",Instant.ofEpochMilli(m.sentAt()).atZone(ZONE).toLocalDate().toString());
        }
        return input.put("message",round.user().message());
    }

}
