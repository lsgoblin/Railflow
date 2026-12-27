package com.railflow.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.railflow.common.ApiException;
import com.railflow.common.ErrorCode;
import com.railflow.common.ModelSlots;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HashSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** Pi selects tools. Only the server has the provider key and can spend the shared quota. */
@Component
@Profile("web")
class AgentModel {
    static final String MODEL = "deepseek-flash";
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(AgentModel.class);
    private final ObjectMapper json;
    private final String key;
    private final URI endpoint;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    @Autowired
    AgentModel(ObjectMapper json, @Value("${DEEPSEEK_API_KEY:}") String key) {
        this(json, key, URI.create("https://api.deepseek.com/chat/completions"));
    }

    AgentModel(ObjectMapper json, String key, URI endpoint) {
        this.json = json;
        this.key = key.strip();
        this.endpoint = endpoint;
    }

    boolean configured() { return !key.isEmpty(); }

    byte[] payload(AgentTurn turn, JsonNode request) throws IOException {
        var messages = request.path("messages");
        var tools = request.path("tools");
        var names = new HashSet<String>();
        if (!MODEL.equals(request.path("model").textValue()) || !messages.isArray() || messages.size() < 2
                || !tools.isArray() || tools.size() != AgentTurn.TOOLS.size()) throw denied();
        for (var tool : tools) {
            if (!"function".equals(tool.path("type").textValue())) throw denied();
            names.add(tool.path("function").path("name").asText());
        }
        if (!names.equals(AgentTurn.TOOLS) || !(messages.get(0) instanceof ObjectNode system)
                || !"system".equals(system.path("role").textValue())) throw denied();
        // Pi appends the absolute working directory even to a custom system prompt.
        String prompt = system.path("content").asText("").replaceFirst("(?s)\\s*<cwd>.*?</cwd>\\s*$", "");
        if (prompt.isBlank() || prompt.contains("<cwd>")) throw denied();
        system.put("content", prompt);
        ObjectNode body = json.createObjectNode().put("model", MODEL).put("stream", true).put("max_tokens", 1024).put("temperature",0);
        body.putObject("thinking").put("type", "disabled");
        body.putObject("response_format").put("type", "json_object");
        body.putObject("stream_options").put("include_usage", true);
        if (turn.explanation()!=null) {
            // Never send the preceding tool transcript, other options, or decision model text to this phase.
            var isolated=body.putArray("messages");
            isolated.addObject().put("role","system").put("content",RailProse.guidance(json.readTree(turn.explanation())));
            isolated.addObject().put("role","user").put("content",turn.explanation());
            return encode(turn,body);
        }
        body.set("messages", messages);
        // Keep the Pi allowlist intact. Do not advertise a search the date guard cannot authorize.
        boolean canSearch=turn.hasDateSource();
        String guidance;
        if (turn.hasResults()) guidance="""
                工具阶段已结束。若 MATCHED，复制最新工具结果 selection 内的 receipt、candidateIds 和已有的 compareSeat，增加 highlight（一个原样字符串 id）。candidateIds 只能含不重复的 id 字符串，不放序号或对象。
                初次路线、日期和展示数量由应用处理；只有变更原行程或补充偏好才附 changes。仅作价格比较不是限席或预算。工具的 nodes、query 和 dateQuote 不得放入 changes。不要输出其他键。
                若没有匹配，不能选项，只说明实际的未完成原因和旅客可以怎么做。""";
        else if (!canSearch) guidance="""
                本轮无可核验的出发日，工具仅可核对目录。日期只在要查车时才必要。
                讨论游玩时先核对旅客实际能用的时段、兴趣和限制。宁可只给一个能做的建议，不把短暂停留排成全天。不要预判排队、营业或现场条件；做不到的事别建议，无法凭观察确认的结论别说死。
                用简短日常口语回答当前问题。纠正上一轮的疏漏后就接着聊，不重复无关提醒。""";
        else if (turn.hasOpenRoute()) guidance="当前行程已有起点、日期和停留城市。若 message 补充目的地，本轮先 search_city 核验全部城市再 search_trains 查全程，不能先给文字答复。若只在当地游玩，说明按已知停留天数怎样取舍；只谈特色和兴趣，不给具体地理定位、方位、距离或营业情况。history 中的 replyExcerpts 是你之前已经说过的内容。若旅客又问相同主题，挑一两处深入讲没提过的建筑、历史或自然风光，不能抄摘录或再列清单。每次回答控制在两百字以内。";
        else guidance=turn.referenceGuide();
        boolean separate=turn.remaining()>=2 && turn.canExplain();
        String output=turn.hasResults() ? "以实际工具结果为准，MATCHED 时必须输出 candidateIds 数组和 highlight；没匹配写 reply。" :
                "只讨论、解释或换选历史方案：仅返回 focus 和必要的 changes，不要返回 reply。其他问题：返回 reply 和必要的 changes，简明纯文本，不用星号，不复述数值。";
        system.put("content",prompt+"\n"+guidance+"\n最终输出 JSON。"+output+(separate ? "若已选中铁路方案，只交付结构化选择，不写 reply，核验后再请你解释。" : "本次是最后一次回答，即使选中方案也要写 reply 说明对旅客的影响，不复述数据。"));
        if (canSearch && !turn.hasResults()) system.put("content",system.path("content").asText()+
                "\n先区分用户要执行查询还是讨论旧结果。凡明确要求重新查询，第一步是直接调用 search_trains，参数可用 task.recheckArgs 并按当轮明确要求调整；即使路线、偏好没变也要执行，不要返回 JSON 代替工具。只有解释和筛选旧结果才用 focus。");
        var offered=body.putArray("tools");
        for (var tool:tools) if (canSearch || !"search_trains".equals(tool.at("/function/name").textValue())) offered.add(tool);
        // A tool would require another model dispatch to consume its result.
        if (turn.remaining() <= 2 || turn.hasResults()) body.put("tool_choice", "none");
        return encode(turn,body);
    }

    private byte[] encode(AgentTurn turn,ObjectNode body) throws IOException {
        byte[] encoded = json.writeValueAsBytes(body);
        String text = new String(encoded, StandardCharsets.UTF_8);
        if (!configured() || text.contains(turn.token) || text.contains(key)) throw denied();
        return encoded;
    }

    private static ApiException denied() { return new ApiException(ErrorCode.AI_TOOL_NOT_ALLOWED); }

    void relay(AgentTurn turn, JsonNode request, HttpServletResponse response) throws IOException {
        byte[] payload = payload(turn, request);
        var outbound = HttpRequest.newBuilder(endpoint).timeout(Duration.ofSeconds(30))
                .header("Authorization", "Bearer " + key).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofByteArray(payload)).build();
        // Pi may start its next request as soon as it sees [DONE], before HTTP EOF.
        // Keep the bounded upstream response private until both the exchange and its permit are closed.
        var events=new java.io.ByteArrayOutputStream();
        try (var slot = ModelSlots.acquire()) {
            var exchange = new Exchange();
            turn.beginModel(payload.length, exchange);
            try {
                turn.check();
                var upstream = exchange.start(http, outbound).join();
                try (var stream = upstream.body()) {
                    if (Thread.currentThread().isInterrupted()) throw new IOException("Provider request interrupted");
                    exchange.attach(stream);
                    turn.check();
                    if (upstream.statusCode() != 200) {
                        LOG.warn("Planner provider HTTP {}", upstream.statusCode());
                        turn.stop(upstream.statusCode() == 429 ? "model_busy" : "model_unavailable");
                        throw new ApiException(ErrorCode.AI_UNAVAILABLE);
                    }
                    if (!upstream.headers().firstValue("content-type").orElse("").startsWith("text/event-stream"))
                        throw denied();
                    byte[] buffer = new byte[8192];
                    for (int n; (n = stream.read(buffer)) >= 0;) {
                        turn.check();
                        if (events.size()+n > 2_097_152) throw denied();
                        events.write(buffer, 0, n);
                    }
                }
            } catch (CompletionException | IOException | java.util.concurrent.CancellationException ex) {
                if (turn.reason() == null) LOG.warn("Planner transport {}", (ex.getCause() == null ? ex : ex.getCause()).getClass().getSimpleName());
                turn.stop(exchange.timedOut || ex.getCause() instanceof java.net.http.HttpTimeoutException
                        ? "model_timeout" : "model_unavailable");
                throw new ApiException(ErrorCode.AI_UNAVAILABLE);
            } finally {
                exchange.run();
                turn.endModel(exchange);
            }
        } catch (ApiException ex) {
            turn.stop(ex.code() == ErrorCode.AI_BUSY ? "model_busy" : "model_unavailable");
            throw ex;
        }
        turn.check();
        response.setContentType("text/event-stream");
        try {
            events.writeTo(response.getOutputStream());
        } catch (IOException failure) {
            turn.stop("model_unavailable");
            throw failure;
        }
    }

    // HttpClient's request timeout alone doesn't cover a stalled streaming body.
    private static final class Exchange implements Runnable {
        private InputStream stream;
        private boolean closed;
        private volatile boolean timedOut;

        synchronized void attach(InputStream stream) {
            if (closed) throw denied();
            this.stream = stream;
        }

        synchronized CompletableFuture<HttpResponse<InputStream>> start(HttpClient client, HttpRequest request) {
            if (closed) throw denied();
            // Cancelled before headers: retain the slot until headers arrive or HttpClient times out.
            // Cancelling just the future would make the permit available while transport is still active.
            var pending = client.sendAsync(request, HttpResponse.BodyHandlers.ofInputStream());
            CompletableFuture.delayedExecutor(30, TimeUnit.SECONDS).execute(() -> {
                timedOut = true;
                run();
            });
            return pending;
        }

        @Override public synchronized void run() {
            closed = true;
            if (stream != null) try { stream.close(); } catch (IOException ignored) {}
            stream = null;
        }
    }
}
