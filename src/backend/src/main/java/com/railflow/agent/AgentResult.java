package com.railflow.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.railflow.common.ApiException;
import com.railflow.common.ErrorCode;
import java.math.BigDecimal;
import java.text.Normalizer;
import java.time.*;
import java.util.*;
import java.util.regex.Pattern;

/** Pi supplies conversational prose and references, never executable commands or raw railway facts. */
final class AgentResult {
    private static final Set<String> FIELDS = Set.of("trip","changes","reply","receipt","candidateIds","focus","missing","compareSeat");
    // Validate the output channel, never classify the user's input or decide what to ask.
    private static final Pattern CLAIM = Pattern.compile("[\\p{N}¥￥$折{}<>]|[零〇一二三四五六七八九十百千万两半]+(?:点|时|分|秒|席|趟|班|座|列|块|角|张|元)|"
            + "有票|无票|票量|票源|库存|充足|富余|[售卖抢订]光|售罄|余量|有座|售完|可购|可买|停运|开行|准点|全网|最[早晚快慢低高省划便]|更[省快早低便贵]|已[经保修写预购]|还剩|空位|订满|售出|余下|仅剩|比.+(?:便宜|省钱|划算|低|贵|快)");
    // A question may ask for passenger preferences, not qualify a specific train or a ranked option.
    private static final Pattern QUESTION = Pattern.compile("(?!.*(?:[这那该此本][班趟列]|本次列车|该车|第.+方案|余票))(?:请问[，,]?)?[^。！？!?；;：:，,、\\r\\n]+[?？]");
    // Advice can describe a next step or trade-off, not assert a property of a specific journey.
    private static final Pattern ADVICE = Pattern.compile("(?:你好|您好|谢谢|好的|没问题|"
            + "(?:(?:如果|若|为了)(?:想|希望|您想)?(?:控制开销|节省时间|减少换乘|节省费用|留出余量)[,，]?)?"
            + "(?:建议|请|可以|不妨|要不|我建议|我们可以|我可以)(?:您|你)?(?:再|先|稍后|优先)?"
            + "(?:核对|看看|看|比较|考虑|确认|补充|调整|重试|再试|查一下|查询|告诉我|留出|选择)"
            + "(?:这些|下列|一下|同席别的|各段的|合适的|更多的|完整的?)?"
            + "(?:完整费用|费用|公布价|组合|方案|席别|行程|日期|时间|出发地|目的地|条件|预算|换乘时间|余量)?)[。！!]?");

    static boolean safeText(String value) {
        String compact=Normalizer.normalize(value,Normalizer.Form.NFKC).replaceAll("[\\s\\p{Z}\\p{Cf}]","");
        return !compact.isEmpty() && !CLAIM.matcher(compact).find();
    }

    static JsonNode summary(JsonNode data) {
        if (!data.has("candidates")) return data;
        ObjectNode copy = data.deepCopy();
        for (var candidate : copy.path("candidates")) {
            var plan = (ObjectNode)candidate.get("plan");
            plan.remove(List.of("trains", "bookingDates", "sources"));
        }
        return copy;
    }

    private static ApiException invalid() { return new ApiException(ErrorCode.AI_INVALID_RESPONSE); }

    static ObjectNode resolve(ObjectMapper json, ObjectNode answer, JsonNode batch, TripMemory memory) {
        answer.fieldNames().forEachRemaining(k -> { if (!FIELDS.contains(k)) throw invalid(); });
        var result = json.createObjectNode();
        var selected = result.putArray("candidates");
        String prose=answer.path("reply").textValue();
        if (prose==null || prose.isBlank() || prose.length()>600) throw invalid();
        // Numeric and railway assertions have no free-text channel. Keep verified cards if commentary fails closed.
        var out=new StringJoiner("\n");
        for (var sentence:prose.strip().split("(?<=[。！？!?])")) {
            if (safeText(sentence) && (QUESTION.matcher(sentence.strip()).matches() || ADVICE.matcher(sentence.strip()).matches())) out.add(sentence.strip());
        }
        if (answer.has("missing")) {
            if (batch!=null || answer.has("focus")) throw invalid();
            var ref=answer.get("missing");
            int count=memory.optionCount(ref);
            if (ref.path("number").intValue()<=count) throw invalid();
            out.add("历史批次 "+ref.get("batch").asText()+" 共有 "+count+" 个方案，没有第 "+ref.get("number").asText()+" 个方案。");
        }
        if (answer.has("focus")) {
            var ref=answer.get("focus");
            var option=memory.focus(ref);
            var route=new StringJoiner("；");
            for (var t:option.path("segments")) route.add(t.path("trainCode").asText()+" "+t.path("from").asText()+" → "+t.path("to").asText()
                    +"（"+t.path("departureAt").asText()+" 至 "+t.path("arrivalAt").asText()+"）");
            out.add("历史批次 "+ref.path("batch").asText()+" 的方案 "+ref.path("number").asText()+"："+route+"。余票以刷新为准。");
            result.set("focus",ref);
        }
        var ids=answer.path("candidateIds");
        if (batch==null) {
            if (!ids.isMissingNode() || answer.has("receipt") || answer.has("compareSeat")) throw invalid();
        } else {
            for (String field:List.of("status","datasetVersion","serverTime","query")) if (batch.has(field)) result.set(field,batch.get(field));
            if (answer.has("receipt") && !answer.get("receipt").equals(batch.get("receipt"))) throw invalid();
            if ("MATCHED".equals(batch.path("status").asText())) {
                var budget=memory.current().path("budget");
                String seat=memory.current().path("seatType").textValue();
                if (budget.isTextual() && (ids.isMissingNode() || ids.isArray() && ids.isEmpty()) && !answer.has("compareSeat")) {
                    for (var c:batch.path("candidates")) if (withinBudget(c,budget.asText(),seat)) throw invalid();
                    return result.put("status","NO_MATCH").put("reply",out.add("本批没有可核实的预算内全程报价，缺价不视为符合预算。").toString());
                }
                if (!ids.isArray() || ids.isEmpty() || ids.size()>4) throw invalid();
                var seen = new HashSet<String>();
                for (var id:ids) {
                    if (!id.isTextual() || !seen.add(id.textValue())) throw invalid();
                    JsonNode found=null;
                    for (var c:batch.path("candidates")) if (id.equals(c.get("id")) && "MATCHED".equals(c.at("/plan/status").asText())) found=c;
                    if (found==null) throw invalid();
                    if (budget.isTextual() && !withinBudget(found,budget.asText(),seat)) throw invalid();
                    selected.add(found);
                }
                if (answer.has("compareSeat")) out.add(compare(selected,answer.path("compareSeat").textValue()));
                if (out.length()==0) out.add("请核对下列区间与公布价。");
            } else {
                if (!ids.isMissingNode() || answer.has("compareSeat")) throw invalid();
                var prefix=batch.path("candidates").path(0);
                String reason=prefix.at("/plan/reason").asText();
                out.add(switch (batch.path("status").asText()) {
                    case "PENDING_DATE" -> "部分日期尚未开放查询。";
                    case "CONNECTION_FAILED" -> "现有车次不能满足衔接条件。";
                    case "NO_MATCH" -> "本次未查到符合条件的完整方案，不代表停运。";
                    case "UPSTREAM_ERROR" -> switch (reason) {
                        case "QUOTA" -> "铁路查询额度已用尽，请稍后再试。";
                        case "RATE_LIMIT" -> "铁路查询过于频繁，请稍后再试。";
                        case "TIMEOUT", "SEARCH_TIMEOUT" -> "铁路查询超时，请重试。";
                        default -> "铁路数据暂不可用，无法核实全程。";
                    };
                    default -> throw invalid();
                });
                if (!prefix.at("/plan/trains").isEmpty()) selected.add(prefix);
            }
        }
        if (out.length()==0) throw invalid();
        return result.put("reply",out.toString());
    }

    private static boolean withinBudget(JsonNode candidate, String budget, String seat) {
        for (var f:candidate.path("fares")) if ((seat==null || seat.equals(f.path("seatType").textValue()))
                && f.path("missingPrices").asInt(-1)==0 && f.path("total").isTextual()
                && new BigDecimal(f.get("total").asText()).compareTo(new BigDecimal(budget))<=0) return true;
        return false;
    }

    private static String compare(JsonNode candidates,String seat) {
        if (seat==null || seat.isBlank()) throw invalid();
        var costs=new TreeMap<BigDecimal,List<Integer>>();
        int i=0, count=0;
        for (var c:candidates) {
            i++;
            for (var fare:c.path("fares")) if (seat.equals(fare.path("seatType").textValue()) && fare.path("total").isTextual()
                    && fare.path("missingPrices").asInt(-1)==0) {
                costs.computeIfAbsent(new BigDecimal(fare.get("total").asText()),x->new ArrayList<>()).add(i);
                count++;
            }
        }
        if (count<2) return "同席别完整公布价不足两项，无法比较全程费用。";
        var first=costs.firstEntry();
        return "仅比较本批所列 "+count+" 项有完整"+seat+"公布价的方案，方案 "+String.join("、",first.getValue().stream().map(Object::toString).toList())
                +" 费用最低（¥"+first.getKey().toPlainString()+"），不含缺价项。";
    }

    static boolean fresh(JsonNode result, OffsetDateTime now) {
        for (var candidate : result.path("candidates")) {
            var trains = candidate.path("plan").path("trains");
            if (!trains.isArray() || trains.isEmpty()) return false;
            for (var train : trains) if (!freshTrain(train,now)) return false;
        }
        return true;
    }

    static boolean freshTrain(JsonNode train,OffsetDateTime now) {
        var stamp = OffsetDateTime.parse(train.at("/tickets/queriedAt").asText());
        return !stamp.isAfter(now) && stamp.plusSeconds(30).isAfter(now)
                && stamp.atZoneSameInstant(TripMemory.ZONE).toLocalDate().equals(now.atZoneSameInstant(TripMemory.ZONE).toLocalDate());
    }

    static void failure(ObjectMapper json, AgentTurn turn) {
        String code = turn.reason() == null ? "invalid_response" : turn.reason();
        if (code.equals("user_cancelled")) {
            turn.emit("cancelled", json.createObjectNode());
            return;
        }
        var frame = json.createObjectNode();
        frame.putObject("error").put("code", code).put("message", message(code));
        turn.emit("failed", frame);
    }

    static String message(String code) {
        return switch (code) {
            case "user_cancelled" -> "已取消本轮。";
            case "deleted", "conflict" -> "会话已删除或修改，请重新打开。";
            case "time_budget", "model_timeout" -> "本轮请求超时，请重试。";
            case "call_budget", "token_budget" -> "本轮查询已达上限，请简化条件后重试。";
            case "model_busy" -> "旅行智能体正忙，请稍后再试。";
            case "session_expired" -> "会话已失效，请重新发起查询。";
            case "dataset_changed" -> "车站目录已更新，请重新查询。";
            case "expired" -> "余票信息已过期，请重新查询。";
            case "tool_failure" -> "查询工具暂时无法完成请求，请核对条件或手动查车。";
            default -> "未能核实规划结果，请稍后重试或手动查车。";
        };
    }
}
