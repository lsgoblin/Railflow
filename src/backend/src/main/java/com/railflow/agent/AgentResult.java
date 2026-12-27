package com.railflow.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.math.BigDecimal;
import java.text.Normalizer;
import java.time.*;
import java.util.*;
import java.util.regex.Pattern;

/** Pi supplies conversational prose and references, never executable commands or raw railway facts. */
final class AgentResult {
    private static final Set<String> FIELDS = Set.of("trip","tripQuote","changes","clear","reply","receipt","candidateIds","focus","missing","compareSeat","dateQuote");
    // Validate the output channel, never classify the user's input or decide what to ask.
    private static final Pattern CLAIM = Pattern.compile("[\\p{N}¥￥$折{}<>]|[零〇一二三四五六七八九十百千万两半]+(?:点|时|分|秒|席|趟|班|座|列|块|角|张|元)|"
            + "有票|无票|没票|票量|票源|库存|充足|富余|[售卖抢订][光完空]|售罄|余量|有座|可购|可买|停运|开行|准点|全网|最[早晚快慢低高省划便]|更[省快早低便贵]|已[经保修写预购]|还剩|空位|订满|售出|余下|仅剩|比.+(?:便宜|省钱|划算|低|贵|快)");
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
        int number=0;
        var ids=copy.putArray("candidateIds");
        for (var candidate : copy.path("candidates")) {
            if (candidate.hasNonNull("id")) {
                String id=copy.path("receipt").asText()+"-"+(++number);
                ((ObjectNode)candidate).put("id",id);
                ids.add(id);
            }
            var plan = (ObjectNode)candidate.get("plan");
            plan.remove(List.of("trains", "bookingDates", "sources"));
        }
        copy.put("note","请核对本轮 message：changes 记录全部增量，特别是撤销及价格偏好原话 pricePreference。仅比较席别时用 compareSeat，不要把偏好改为硬限制。");
        return copy;
    }

    static ObjectNode resolve(ObjectMapper json, ObjectNode answer, JsonNode batch, TripMemory memory) {
        answer.fieldNames().forEachRemaining(k -> { if (!FIELDS.contains(k)) throw new AgentRejection("model.unknownField"); });
        var result = json.createObjectNode();
        var selected = result.putArray("candidates");
        String prose=answer.path("reply").textValue();
        var pending=answer.at("/changes/pending");
        if (prose==null && !answer.has("reply") && (batch!=null || answer.has("focus") || answer.has("missing") || pending.isTextual())) prose="";
        if (prose==null || prose.length()>600) throw new AgentRejection("model.reply");
        // Numeric and railway assertions have no free-text channel. Keep verified cards if commentary fails closed.
        var out=new StringJoiner("\n");
        for (var sentence:prose.strip().split("(?<=[。！？!?])")) {
            if (safeText(sentence) && (QUESTION.matcher(sentence.strip()).matches() || ADVICE.matcher(sentence.strip()).matches())) out.add(sentence.strip());
        }
        if (answer.has("missing")) {
            if (batch!=null || answer.has("focus")) throw new AgentRejection("receipt.historyConflict");
            var ref=answer.get("missing");
            int count=memory.optionCount(ref);
            if (ref.path("number").intValue()<=count) throw new AgentRejection("receipt.notMissing");
            out.add("历史批次 "+ref.get("batch").asText()+" 共有 "+count+" 个方案，没有第 "+ref.get("number").asText()+" 个方案。");
        }
        if (answer.has("focus")) {
            var ref=answer.get("focus");
            var option=memory.focus(ref);
            var route=new StringJoiner("；");
            for (var t:option.path("segments")) route.add(t.path("trainCode").asText()+" "+t.path("from").asText()+" → "+t.path("to").asText()
                    +"（"+t.path("departureAt").asText()+" 至 "+t.path("arrivalAt").asText()+"）");
            out.add("历史批次 "+ref.path("batch").asText()+" 的方案 "+ref.path("number").asText()+"："+route+"。余票以刷新为准。");
            var fares=new StringJoiner("、");
            JsonNode lowest=null;
            for (var fare:option.path("fares")) {
                if (fare.path("missingPrices").asInt(-1)!=0 || !fare.path("total").isTextual()) continue;
                fares.add(fare.path("seatType").asText()+" ¥"+fare.path("total").asText());
                if (lowest==null || new BigDecimal(fare.path("total").asText()).compareTo(new BigDecimal(lowest.path("total").asText()))<0) lowest=fare;
            }
            out.add(fares.length()==0 ? "该项没有完整的历史公布价。" : "该项历史全程公布价："+fares+"。");
            if (lowest!=null && memory.current().has("pricePreference"))
                out.add("历史比价："+compare(memory.options(ref),lowest.path("seatType").asText()));
            result.set("focus",ref);
        }
        var ids=answer.path("candidateIds");
        if (batch==null) {
            if (!ids.isMissingNode() || answer.has("receipt") || answer.has("compareSeat")) throw new AgentRejection("receipt.absent");
        } else {
            for (String field:List.of("status","datasetVersion","serverTime","query")) if (batch.has(field)) result.set(field,batch.get(field));
            if (answer.has("receipt") && !answer.get("receipt").equals(batch.get("receipt"))) throw new AgentRejection("receipt.mismatch");
            if ("MATCHED".equals(batch.path("status").asText())) {
                var budget=memory.current().path("budget");
                String seat=memory.current().path("seatType").textValue();
                if (budget.isTextual() && (ids.isMissingNode() || ids.isArray() && ids.isEmpty()) && !answer.has("compareSeat")) {
                    for (var c:batch.path("candidates")) if (withinBudget(c,budget.asText(),seat)) throw new AgentRejection("business.omittedAffordable");
                    return result.put("status","NO_MATCH").put("reply",out.add("本批没有可核实的预算内全程报价，缺价不视为符合预算。").toString());
                }
                if (!ids.isArray() || ids.isEmpty() || ids.size()>4) throw new AgentRejection("model.selection");
                var seen = new HashSet<String>();
                for (var id:ids) {
                    if (!id.isTextual()) throw new AgentRejection("model.candidateId");
                    JsonNode found=null;
                    int number=0;
                    for (var c:batch.path("candidates")) {
                        String ref=batch.path("receipt").asText()+"-"+(++number);
                        if ((id.equals(c.get("id")) || batch.has("receipt") && ref.equals(id.textValue()))
                                && c.hasNonNull("id") && "MATCHED".equals(c.at("/plan/status").asText())) found=c;
                    }
                    if (found==null) throw new AgentRejection("receipt.candidate");
                    if (!seen.add(found.path("id").asText())) throw new AgentRejection("model.candidateId");
                    if (budget.isTextual() && !withinBudget(found,budget.asText(),seat)) throw new AgentRejection("business.budget");
                    if (selected.size()<batch.path("limit").asInt(4)) selected.add(found);
                }
                var comparison=answer.has("compareSeat") ? answer.get("compareSeat") : batch.get("compareSeat");
                if (comparison!=null && selected.size()>1) out.add(compare(selected,comparison.textValue()));
                if (memory.priorFocus()!=null) {
                    var ref=memory.priorFocus();
                    out.add("上一焦点为批次 "+ref.path("batch").asText()+" 的方案 "+ref.path("number").asText()+"，以下为重新核验的方案。");
                    result.set("priorFocus",ref);
                }
                if (out.length()==0) out.add("请核对下列区间与公布价。");
            } else {
                if (!ids.isMissingNode() || answer.has("compareSeat")) throw new AgentRejection("receipt.incomplete");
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
                    default -> throw new AgentRejection("receipt.status");
                });
                if (!prefix.at("/plan/trains").isEmpty()) selected.add(prefix);
            }
        }
        if (out.length()==0 && pending.isTextual()) {
            // Pi chooses the question. Only render known field references, never discarded model prose.
            String question=switch (TripMemory.pendingKey(pending)) {
                case "destination" -> "接下来想去哪里？";
                case "origin" -> "准备从哪里出发？";
                case "travelDate" -> "您打算哪天出发？";
                case "via" -> "途经和停留安排还保留吗？";
                default -> "";
            };
            if (!question.isEmpty()) out.add(question);
        }
        if (out.length()==0 && memory.revised() && !memory.current().has("pending"))
            out.add("已更新出行条件，本轮未查车。");
        if (out.length()==0) throw new AgentRejection(pending.isTextual() ? "model.questionFiltered" : "model.proseFiltered");
        return result.put("reply",out.toString());
    }

    private static boolean withinBudget(JsonNode candidate, String budget, String seat) {
        for (var f:candidate.path("fares")) if ((seat==null || seat.equals(f.path("seatType").textValue()))
                && f.path("missingPrices").asInt(-1)==0 && f.path("total").isTextual()
                && new BigDecimal(f.get("total").asText()).compareTo(new BigDecimal(budget))<=0) return true;
        return false;
    }

    private static String compare(JsonNode candidates,String seat) {
        if (seat==null || seat.isBlank()) throw new AgentRejection("model.compareSeat");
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
            for (var train : trains) if (!com.railflow.rail.AgentInventory.fresh(train,now)) return false;
        }
        return true;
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
            case "tool_arguments" -> "查询条件格式不正确，请核对条件或手动查车。";
            default -> "未能核实规划结果，请稍后重试或手动查车。";
        };
    }
}
