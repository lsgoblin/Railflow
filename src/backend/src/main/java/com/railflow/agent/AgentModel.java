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
        body.putObject("stream_options").put("include_usage", true);
        body.set("messages", messages);
        // Keep the Pi allowlist intact. Do not advertise a search the date guard cannot authorize.
        boolean canSearch=turn.hasDateSource();
        if (!canSearch) system.put("content",prompt+"\n本轮权限：无可核验的出发日，仅可核对目录。规划时先记录旅客已给的条件、停留和偏好，补问出发日期，不尝试查车。");
        else if (turn.hasFocus()) system.put("content",prompt+"\n当前焦点：task.focusedPlan 是上一方案和原查询参数，不是本轮回执。旅客要修改方案时，直接将 query 按新要求修改后调用 search_trains，取得回执才能交付。不要仅更新 changes。仅回顾、咨询时不必查车。");
        var offered=body.putArray("tools");
        for (var tool:tools) if (canSearch || !"search_trains".equals(tool.at("/function/name").textValue())) offered.add(tool);
        // A tool would require another model dispatch to consume its result.
        if (turn.remaining() <= 2) body.put("tool_choice", "none");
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
                    response.setContentType("text/event-stream");
                    var output = response.getOutputStream();
                    byte[] buffer = new byte[8192];
                    int total = 0;
                    for (int n; (n = stream.read(buffer)) >= 0;) {
                        turn.check();
                        if ((total += n) > 2_097_152) throw denied();
                        output.write(buffer, 0, n);
                        output.flush();
                    }
                }
            } catch (CompletionException | IOException | java.util.concurrent.CancellationException ex) {
                if (turn.reason() == null) LOG.warn("Planner transport {}", (ex.getCause() == null ? ex : ex.getCause()).getClass().getSimpleName());
                turn.stop(exchange.timedOut || ex.getCause() instanceof java.net.http.HttpTimeoutException
                        ? "model_timeout" : "model_unavailable");
                if (response.isCommitted()) return;
                throw new ApiException(ErrorCode.AI_UNAVAILABLE);
            } finally {
                exchange.run();
                turn.endModel(exchange);
            }
        } catch (ApiException ex) {
            turn.stop(ex.code() == ErrorCode.AI_BUSY ? "model_busy" : "model_unavailable");
            if (!response.isCommitted()) throw ex;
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
