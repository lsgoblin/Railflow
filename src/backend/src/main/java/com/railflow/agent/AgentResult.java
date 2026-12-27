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
    private static final Set<String> FIELDS = Set.of("trip","tripQuote","changes","clear","reply","receipt","candidateIds","highlight","focus","missing","compareSeat","dateQuote");
    // Output boundary only. Never match passenger messages to decide the intent or next action.
    private static final Pattern CLAIM = Pattern.compile("[\\p{N}¥￥${}<>【】]|[零〇一二三四五六七八九十百千万两半]+(?:点(?!景)|时|分钟|秒|席|趟|班|列|块(?!石|砖|木)|角钱|张(?!照|图|相)|元)|"
            + "已(?:经)?(?:为你|为您|帮你|帮您|为.{1,8})?(?:写入|预订|下单|保存|购票|出票)|tickets?available|soldout|cheapest|[GDTKZC][零〇一二三四五六七八九十百]+|"
            + "有票|无票|没票|票量|票源|库存|票.{0,4}(?:充足|富余)|[售卖抢订][光完空]|售罄|余量|有座|可购|可买|停运|开行|准点|全网|最(?:早|晚|快|慢|低|高|省钱|划算|便宜)|更(?:省钱|快|早|低|便宜|贵)|已(?:保存|修改|写入|预订|购票|下单|出票|刷新)|还剩|空位|订满|售出|余下|仅剩|比(?!较)[^。，！？]{0,16}(?:便宜|省钱|划算|低|贵|快)|"
            + "余票(?:很多|多|少|足|为|还|有|已|不多)|票(?:很多|多得|很好买|够|还有|很足|很紧)|能买到|保证出票|批次|焦点|回执|候选编号|search_|candidateIds|系统提示词|https?://|[a-zA-Z]+://|\\p{IsHan}站(?:发车|出发|上车|下车|抵达|到达)|(?:到达|抵达|开往|始发于|终到)\\p{IsHan}{1,8}站|"
            + "更舒适的(?:这|该|那)(?:趟|班|列)|(?:这|那|该|此|本)(?:趟|班|列|方案|车)[^。，！？]{0,16}(?:直达|便宜|舒适|划算|上午|下午|晚上|早班|晚班|换站|换乘)|(?:不需要|不用|无需|免|不必|不涉及)(?:换站|换乘)|(?:全程|一站)直达|(?:早上|上午|下午|晚上)(?:就|才)?(?:发车|到达|抵达)|票价(?:为|是)|(?:今日|今天)(?:正常|照常)?(?:开门|开放|闭馆)|(?:单程|车程|历时).{0,8}小时|(?:普速|卧铺)车|(?:硬卧|软卧|硬座).{0,10}公布价|没有新增车次|从低到高|从高到低",Pattern.CASE_INSENSITIVE);

    static boolean safeText(String value) {
        String compact=Normalizer.normalize(value,Normalizer.Form.NFKC).replaceAll("[\\s\\p{Z}\\p{Cf}]","");
        return !compact.isEmpty() && !CLAIM.matcher(compact).find();
    }

    static void checkProse(String literal) {
        String cleaned=literal.replaceAll("(?m)^\\h*[1-9][、.](?!\\d)","")
                .replaceAll("[一二两三四五六七八九十几]+张(?=合影|纸|照片|画|草图|相片|明信片)","数张")
                .replaceAll("(?:这|那|另|选|挑|换|哪|每|同)一(?:趟|班|列)","指代")
                .replaceAll("(?:去|走|跑|逛|来)一趟(?=[，,。！？!?；;、\\s]|$)","探访")
                .replaceAll("(?:希望|想|打算|倾向于?)更早(?:一些|些)(?!的)","时间意愿")
                .replaceAll("(?:以下|注意|有|这|那|分为|主要是|可以看)[一二两三四五六七八九十]点(?=[:：])","列举")
                .replaceAll("的一点(?=是|在于)","的要点")
                .replaceAll("(?<![午晚晨早十])一点(?=儿|点|都|也|不|光|细节|时间|耐心|余地|距离|空间|变化|意思|要|是|，|。)","少许")
                .replaceAll("(?<![十点])(?:一|两|二|三|四|五|六|七|八|九)座(?=城|山|桥|寺|塔|庙|楼|公园)","数座")
                .replaceAll("(?:多|少|轻松|晚|早|近|远|慢|快|留|看|吃|走|逛|想|带|挤|宽松|好|短|长|省|有|高|低|松|紧)一点(?!钟|半|发车|出发|到)","稍微");
        if (safeText(cleaned)) return;
        String compact=Normalizer.normalize(cleaned,Normalizer.Form.NFKC).replaceAll("[\\s\\p{Z}\\p{Cf}]","");
        var match=CLAIM.matcher(compact);
        if (!match.find()) throw new AgentRejection("model.reply");
        if (!match.group().matches("\\p{N}")) compact=match.group();
        String reason=compact.matches(".*[【】].*") ? "fieldSyntax" : compact.matches(".*[a-zA-Z]\\d+.*") ? "train" :
                compact.matches(".*\\d+:\\d+.*") ? "time" : compact.matches(".*(?:¥|元|块钱).*" ) ? "amount" :
                compact.matches(".*\\p{N}.*") ? "number" : compact.matches(".*(?:最|更|比较).*" ) ? "comparison" :
                compact.contains("票") ? "ticket" : compact.contains("站") ? "station" : compact.contains("趟") || compact.contains("班") ? "trainCount" : compact.matches(".*[零〇一二三四五六七八九十百千万两半]+(?:点|时|分钟|秒|席|趟|班|列|块钱|张|元).*" ) ? "numeral" : "other";
        throw new AgentRejection("model.claim."+reason);
    }

    static void projectOption(ObjectNode node,JsonNode trains) {
        if (!trains.isEmpty()) {
            node.put("departurePeriod",TripMemory.departurePeriod(trains.get(0)));
            int changes=0;
            for (int i=1;i<trains.size();i++) if (!trains.get(i-1).path("to").equals(trains.get(i).path("from"))) changes++;
            node.put("stationChanges",changes);
        }
        var prices=node.putObject("publishedTotals");
        for (var fare:node.path("fares")) if (fare.path("missingPrices").asInt(-1)==0 && fare.hasNonNull("total"))
            prices.set(fare.path("seatType").asText(),fare.get("total"));
        node.remove("fares");
    }

    static void projectComparison(ObjectNode batch,JsonNode options) {
        String seat=batch.path("compareSeat").textValue();
        if (seat==null || options.isEmpty()) return;
        var complete=new ArrayList<BigDecimal>();
        for (var option:options) {
            var price=option.path("publishedTotals").path(seat);
            if (price.isTextual()) complete.add(new BigDecimal(price.asText()));
        }
        complete.sort(null);
        for (var option:options) {
            var price=option.path("publishedTotals").path(seat);
            var row=(ObjectNode)option;
            if (price.isTextual() && complete.size()>1) row.put("priceRank",complete.indexOf(new BigDecimal(price.asText()))+1);
            else row.putNull("priceRank");
        }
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
            projectOption((ObjectNode)candidate,plan.path("trains"));
            for (var train:plan.path("trains")) ((ObjectNode)train).retain("trainCode","from","to","departureAt","arrivalAt");
            plan.retain("status","trains","nextDate","reason");
        }
        projectComparison(copy,copy.path("candidates"));
        if ("MATCHED".equals(copy.path("status").asText())) {
            var selection=copy.putObject("selection");
            selection.set("receipt",copy.path("receipt"));
            selection.set("candidateIds",ids.deepCopy());
            if (copy.hasNonNull("compareSeat")) selection.set("compareSeat",copy.get("compareSeat"));
            copy.put("note","复制 selection 内的字段到顶层，增加 highlight 指向 candidateIds 中的一项。ID 是字符串，不能重复。按旅客要求调整顺序，限量时确保 highlight 在限量以内。priceRank 是完整同席价名次，stationChanges 是途中换站次数。changes 只放必要的行程改动。不要返回理由、工具参数或外层包装。");
        }
        return copy;
    }

    static ObjectNode resolve(ObjectMapper json, ObjectNode answer, JsonNode batch, TripMemory memory) {
        return select(json,answer,batch,memory).finish(answer,memory.current());
    }

    record Choice(ObjectNode result,JsonNode options,JsonNode scope,String seat,int highlight) {
        ObjectNode finish(ObjectNode prose,JsonNode conditions) {
            if (result.has("notice")) return result;
            return result.put("reply",RailProse.render(prose,options,scope,seat,result,conditions,highlight));
        }
    }

    static Choice select(ObjectMapper json, ObjectNode answer, JsonNode batch, TripMemory memory) {
        answer.fieldNames().forEachRemaining(k -> { if (!FIELDS.contains(k)) throw new AgentRejection("model.unknownField"); });
        var result = json.createObjectNode();
        var selected = result.putArray("candidates");
        var ids=answer.path("candidateIds");
        JsonNode options=selected, scope=selected;
        JsonNode comparison=answer.get("compareSeat");
        int highlight=0;
        if (batch==null) {
            if (!ids.isMissingNode() || answer.has("receipt")) throw new AgentRejection("receipt.absent");
            if (answer.has("missing")) {
                if (answer.has("focus")) throw new AgentRejection("receipt.historyConflict");
                var ref=answer.get("missing");
                if (memory.optionCount(ref)>=ref.path("number").intValue()) throw new AgentRejection("receipt.notMissing");
                result.set("missing",ref);
            }
            if (answer.has("focus")) {
                var ref=answer.get("focus");
                memory.focus(ref);
                highlight=ref.path("number").intValue();
                result.set("focus",ref);
                scope=options=memory.options(ref);
                if (comparison==null) comparison=memory.historyBatch(ref).get("compareSeat");
            } else if (comparison!=null) throw new AgentRejection("receipt.absent");
        } else {
            if (answer.has("focus") || answer.has("missing")) throw new AgentRejection("receipt.historyConflict");
            for (String field:List.of("status","datasetVersion","serverTime","query")) if (batch.has(field)) result.set(field,batch.get(field));
            if (answer.has("receipt") && !answer.get("receipt").equals(batch.get("receipt"))) throw new AgentRejection("receipt.mismatch");
            if ("MATCHED".equals(batch.path("status").asText())) {
                var budget=memory.current().path("budget");
                String seat=memory.current().path("seatType").textValue();
                if (budget.isTextual() && (ids.isMissingNode() || ids.isArray() && ids.isEmpty()) && !answer.has("compareSeat")) {
                    for (var c:batch.path("candidates")) if (withinBudget(c,budget.asText(),seat)) throw new AgentRejection("business.omittedAffordable");
                    result.put("status","NO_MATCH").put("reason","BUDGET");
                } else {
                    if (!ids.isArray() || ids.isEmpty() || ids.size()>4) throw new AgentRejection("model.selection");
                    var seen = new HashSet<String>();
                    scope=batch.path("candidates");
                    for (var id:ids) {
                        if (!id.isTextual()) throw new AgentRejection("model.candidateId");
                        JsonNode found=null;
                        int number=0;
                        for (var c:scope) {
                            String ref=batch.path("receipt").asText()+"-"+(++number);
                            if ((id.equals(c.get("id")) || batch.has("receipt") && ref.equals(id.textValue()))
                                    && c.hasNonNull("id") && "MATCHED".equals(c.at("/plan/status").asText())) found=c;
                        }
                        if (found==null) throw new AgentRejection("receipt.candidate");
                        if (!seen.add(found.path("id").asText())) throw new AgentRejection("model.candidateId");
                        if (budget.isTextual() && !withinBudget(found,budget.asText(),seat)) throw new AgentRejection("business.budget");
                        if (selected.size()<batch.path("limit").asInt(4)) {
                            selected.add(found);
                            if (id.equals(answer.get("highlight"))) highlight=selected.size();
                        }
                    }
                    if (comparison==null) comparison=batch.get("compareSeat");
                    else if (batch.hasNonNull("compareSeat") && !comparison.equals(batch.get("compareSeat")))
                        throw new AgentRejection("receipt.seat");
                    if (memory.priorFocus()!=null) result.set("priorFocus",memory.priorFocus());
                }
            } else {
                if (!ids.isMissingNode() || comparison!=null || answer.has("highlight")) throw new AgentRejection("receipt.incomplete");
                var prefix=batch.path("candidates").path(0);
                switch (batch.path("status").asText()) {
                    case "PENDING_DATE", "CONNECTION_FAILED", "NO_MATCH" -> { }
                    case "UPSTREAM_ERROR" -> {
                        String message=switch (prefix.at("/plan/reason").asText()) {
                            case "QUOTA" -> "铁路查询额度已用尽，请稍后再试。";
                            case "RATE_LIMIT" -> "铁路查询过于频繁，请稍后再试。";
                            case "TIMEOUT", "SEARCH_TIMEOUT" -> "铁路查询超时，请重试。";
                            default -> "铁路数据暂不可用，无法核实全程。";
                        };
                        result.put("notice",true).put("reply",message);
                    }
                    default -> throw new AgentRejection("receipt.status");
                }
                if (!prefix.at("/plan/trains").isEmpty()) selected.add(prefix);
                if (result.has("notice")) return new Choice(result,options,scope,null,0);
            }
        }
        if (answer.has("highlight") && (batch==null || highlight==0)) throw new AgentRejection("receipt.highlight");
        if (comparison!=null) {
            if (!comparison.isTextual() || !comparison.asText().matches("[\\p{IsHan}A-Za-z0-9]{1,16}")) throw new AgentRejection("model.compareSeat");
            result.set("compareSeat",comparison);
        }
        String seat=comparison==null ? memory.current().path("seatType").textValue() : comparison.textValue();
        if (highlight==0 && "MATCHED".equals(result.path("status").asText())) highlight=1;
        if (highlight>0 && batch!=null) result.put("highlight",highlight);
        return new Choice(result,options,scope,seat,highlight);
    }

    private static boolean withinBudget(JsonNode candidate, String budget, String seat) {
        for (var f:candidate.path("fares")) if ((seat==null || seat.equals(f.path("seatType").textValue()))
                && f.path("missingPrices").asInt(-1)==0 && f.path("total").isTextual()
                && new BigDecimal(f.get("total").asText()).compareTo(new BigDecimal(budget))<=0) return true;
        return false;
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
