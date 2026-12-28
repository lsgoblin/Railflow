package com.railflow.common;

import org.springframework.http.HttpStatus;

/**
 * Error codes of the MVP contract (docs/design/mvp-contract.md §8).
 *
 * <p>The HTTP status is fixed per code so that the single error envelope
 * {@code {"error":{"code","message"}}} stays consistent.
 */
public enum ErrorCode {

    VALIDATION_FAILED(HttpStatus.UNPROCESSABLE_ENTITY, "请求参数不合法"),
    SAME_STATION(HttpStatus.UNPROCESSABLE_ENTITY, "起站与终站不能相同"),
    DATE_OUTSIDE_COVERAGE(HttpStatus.UNPROCESSABLE_ENTITY, "日期超出可规划范围"),
    SEGMENT_ORDER_INVALID(HttpStatus.UNPROCESSABLE_ENTITY, "所乘区间序号或站点不匹配"),

    AUTH_REQUIRED(HttpStatus.UNAUTHORIZED, "请登录"),
    INVALID_CREDENTIALS(HttpStatus.UNAUTHORIZED, "账号或密码错误"),
    ACCOUNT_EXISTS(HttpStatus.CONFLICT, "账号已存在，请更换账号或返回登录"),
    FORBIDDEN(HttpStatus.FORBIDDEN, "无法访问此内容"),

    DATASET_NOT_FOUND(HttpStatus.NOT_FOUND, "数据版本不存在"),
    STATION_NOT_FOUND(HttpStatus.NOT_FOUND, "站点在该数据版本中不存在"),
    TRIP_NOT_FOUND(HttpStatus.NOT_FOUND, "车次在该数据版本中不存在"),
    NOT_FOUND(HttpStatus.NOT_FOUND, "请求的路径不存在"),

    DATASET_NOT_ACTIVE(HttpStatus.CONFLICT, "该数据版本尚未激活"),
    ITINERARY_CONFLICT(HttpStatus.CONFLICT, "行程已在其他位置修改，请核对最新版本"),
    REQUEST_CONFLICT(HttpStatus.CONFLICT, "该请求编号已用于其他操作"),
    CHAT_CONFLICT(HttpStatus.CONFLICT, "会话正在处理或已被修改，请重新打开后核对"),
    SERVICE_NOT_RUNNING(HttpStatus.CONFLICT, "所选服务日没有该车次的可用记录"),

    DATASET_NOT_READY(HttpStatus.SERVICE_UNAVAILABLE, "暂无可用的已激活数据版本"),
    DATABASE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "数据库暂不可用"),

    PLACE_SEARCH_NOT_CONFIGURED(HttpStatus.SERVICE_UNAVAILABLE, "普通地点搜索尚未配置"),
    PLACE_SEARCH_PERMISSION_DENIED(HttpStatus.SERVICE_UNAVAILABLE, "高德地点查询权限不足"),
    PLACE_SEARCH_QUOTA_EXCEEDED(HttpStatus.TOO_MANY_REQUESTS, "高德地点查询额度已用尽或受限"),
    PLACE_SEARCH_RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS, "地点搜索过于频繁，请稍后重试"),
    PLACE_SEARCH_TIMEOUT(HttpStatus.GATEWAY_TIMEOUT, "高德地点查询超时，请重试"),
    PLACE_SEARCH_UNAVAILABLE(HttpStatus.BAD_GATEWAY, "高德地点搜索暂不可用"),

    AI_NOT_CONFIGURED(HttpStatus.SERVICE_UNAVAILABLE, "AI 助手尚未配置"),
    AI_LOCAL_ONLY(HttpStatus.FORBIDDEN, "AI 助手当前仅供本机访问"),
    AI_TOOL_NOT_ALLOWED(HttpStatus.FORBIDDEN, "本轮未授权该工具调用"),
    AI_ITINERARY_VERSION_MISMATCH(HttpStatus.CONFLICT, "行程版本已变化"),
    AI_BUSY(HttpStatus.TOO_MANY_REQUESTS, "AI 助手正在处理其他请求，请稍后重试"),
    AI_TIMEOUT(HttpStatus.GATEWAY_TIMEOUT, "AI 请求超时，请重试"),
    AI_INVALID_RESPONSE(HttpStatus.UNPROCESSABLE_ENTITY, "AI 未返回完整有效的行程条件，请重试"),
    AI_UNAVAILABLE(HttpStatus.BAD_GATEWAY, "AI 服务暂不可用，请稍后重试"),

    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "服务内部错误");

    private final HttpStatus httpStatus;
    private final String defaultMessage;

    ErrorCode(HttpStatus httpStatus, String defaultMessage) {
        this.httpStatus = httpStatus;
        this.defaultMessage = defaultMessage;
    }

    public HttpStatus httpStatus() {
        return httpStatus;
    }

    public String defaultMessage() {
        return defaultMessage;
    }
}
