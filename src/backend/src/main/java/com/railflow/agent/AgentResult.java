package com.railflow.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.railflow.common.ApiException;
import com.railflow.common.ErrorCode;
import java.io.IOException;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

/** Never render arbitrary assistant text as a train, a price or an availability claim. */
final class AgentResult {
    private static final Map<String,String> REPLIES = Map.of(
            "ASK_DATE", "你打算哪天出发？请告诉我具体日期。",
            "ASK_ORIGIN", "从哪座城市或哪座车站出发？",
            "ASK_DESTINATION", "你想去哪个城市或车站？",
            "ASK_CLARIFY", "请再确认一下城市、车站和出行条件。",
            "UNSUPPORTED", "我现在可以帮你查询铁路方案和公布价，不会修改或保存行程。"
    );

    static JsonNode summary(JsonNode data) {
        if (!data.has("candidates")) return data;
        ObjectNode copy = data.deepCopy();
        for (var candidate : copy.path("candidates")) {
            var plan = (ObjectNode)candidate.get("plan");
            plan.remove(List.of("trains", "bookingDates", "sources"));
        }
        return copy;
    }

    static ObjectNode resolve(ObjectMapper json, String raw, JsonNode batch) throws IOException {
        var answer = json.readTree(raw);
        if (answer == null || !answer.isObject()) throw invalid();
        var result = json.createObjectNode();
        var selected = result.putArray("candidates");
        String action = answer.path("action").asText("");
        if (batch == null && answer.size() == 1 && REPLIES.containsKey(action))
            return result.put("reply", REPLIES.get(action));
        if (batch == null) throw invalid();
        for (String field : List.of("status", "serverTime", "datasetVersion")) result.set(field, batch.get(field));
        String status = batch.path("status").asText();
        if ("NO_RESULT".equals(action) && answer.size() == 1) {
            var prefix = batch.path("candidates").path(0);
            String reason = prefix.path("plan").path("reason").asText();
            String reply = switch (status) {
                case "PENDING_DATE" -> "部分日期尚未开放查询，请在开放后重查。";
                case "CONNECTION_FAILED" -> "现有车次不能满足衔接条件。";
                case "NO_MATCH" -> "本次未查到符合条件的完整方案，不代表停运。";
                case "UPSTREAM_ERROR" -> switch (reason) {
                    case "QUOTA" -> "铁路查询额度已用尽，请稍后再试。";
                    case "RATE_LIMIT" -> "铁路查询过于频繁，请稍后再试。";
                    case "TIMEOUT", "SEARCH_TIMEOUT" -> "铁路查询超时，请重试。";
                    case "EXPIRED" -> "票态已过期，请重新查询。";
                    default -> "铁路数据暂不可用，无法核实全程。";
                };
                default -> throw invalid();
            };
            if (!prefix.path("plan").path("trains").isEmpty()) selected.add(prefix);
            return result.put("reply", reply);
        }
        var ids = answer.path("candidateIds");
        if (!"RECOMMEND".equals(action) || !"MATCHED".equals(status) || answer.size() != 2
                || !ids.isArray() || ids.isEmpty() || ids.size() > 4) throw invalid();
        var seen = new HashSet<String>();
        for (var id : ids) {
            if (!id.isTextual() || !seen.add(id.textValue())) throw invalid();
            JsonNode found = null;
            for (var candidate : batch.path("candidates")) {
                if (id.equals(candidate.get("id")) && "MATCHED".equals(candidate.path("plan").path("status").asText()))
                    found = candidate;
            }
            if (found == null) throw invalid();
            selected.add(found);
        }
        return result.put("reply", "按推荐顺序列出本次查到的方案。仅比较同席别的完整公布价，不保证全网最低。");
    }

    private static ApiException invalid() { return new ApiException(ErrorCode.AI_INVALID_RESPONSE); }

    static boolean fresh(JsonNode result, OffsetDateTime now) {
        var beijing = ZoneId.of("Asia/Shanghai");
        for (var candidate : result.path("candidates")) {
            var trains = candidate.path("plan").path("trains");
            if (!trains.isArray() || trains.isEmpty()) return false;
            for (var train : trains) {
                var stamp = OffsetDateTime.parse(train.path("tickets").path("queriedAt").asText());
                if (stamp.isAfter(now) || !stamp.plusSeconds(30).isAfter(now)
                        || !stamp.atZoneSameInstant(beijing).toLocalDate().equals(now.atZoneSameInstant(beijing).toLocalDate()))
                    return false;
            }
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
            case "model_busy" -> "规划师正忙，请稍后再试。";
            case "session_expired" -> "会话已失效，请重新发起查询。";
            case "dataset_changed" -> "车站目录已更新，请重新查询。";
            case "expired" -> "余票信息已过期，请重新查询。";
            case "tool_failure" -> "查询工具暂时无法完成请求，请核对条件或手动查车。";
            default -> "未能核实规划结果，请稍后重试或手动查车。";
        };
    }
}
