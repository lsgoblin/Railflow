package com.railflow.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.railflow.common.ApiException;
import com.railflow.common.ErrorCode;

final class AiRailAdvice {
    static final String PROMPT = """
            你判断 RailFlow 本轮铁路查询的受控下一步。输入是服务端核验的工具结果摘要。
            若结果说明用户可补充有效条件，选择 ASK；否则选择 EXPLAIN。只输出 {"action":"ASK"} 或 {"action":"EXPLAIN"}。
            不输出问句、事实、工具名、请求参数或授权信息。回复所用事实由服务端提供。
            """;

    private AiRailAdvice() {}

    static String action(JsonNode result) {
        if (result != null && result.isObject() && result.size() == 1) {
            String action = result.path("action").textValue();
            if ("ASK".equals(action) || "EXPLAIN".equals(action)) return action;
        }
        throw new ApiException(ErrorCode.AI_INVALID_RESPONSE);
    }
}
