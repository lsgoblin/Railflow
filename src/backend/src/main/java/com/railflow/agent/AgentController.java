package com.railflow.agent;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.railflow.auth.SameOrigin;
import com.railflow.auth.SessionAccess;
import com.railflow.common.ApiException;
import com.railflow.common.ErrorCode;
import com.railflow.common.Params;
import com.railflow.rail.AgentRailService;
import jakarta.annotation.PreDestroy;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.servlet.http.HttpSessionBindingEvent;
import jakarta.servlet.http.HttpSessionBindingListener;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import java.util.concurrent.*;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.util.WebUtils;

@RestController
@Profile("web")
@RequestMapping("/api/agent")
class AgentController {
    private final ObjectMapper json;
    private final AgentModel model;
    private final PiProcessManager manager;
    private final AgentRailService railway;
    private final Map<String, AgentTurn> running = new ConcurrentHashMap<>();
    private final Semaphore processes = new Semaphore(2);
    private final ScheduledThreadPoolExecutor timer = new ScheduledThreadPoolExecutor(2, r -> {
        var thread = new Thread(r, "agent-deadline");
        thread.setDaemon(true);
        return thread;
    });

    AgentController(ObjectMapper mapper, AgentModel model, PiProcessManager manager, AgentRailService railway) {
        json = mapper.copy().enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION);
        this.model = model;
        this.manager = manager;
        this.railway = railway;
        timer.setRemoveOnCancelPolicy(true);
    }

    @PreDestroy void shutdown() {
        running.values().forEach(turn -> turn.stop("shutdown"));
        timer.shutdownNow();
    }

    private static final class Conversation {
        final UUID id = UUID.randomUUID();
        final Deque<Map<String,String>> history = new ArrayDeque<>();
        volatile AgentTurn active;
    }

    // Login and logout invalidate the Servlet Session; no history follows an account to another browser.
    private static final class Conversations implements HttpSessionBindingListener {
        final Map<UUID,Conversation> chats = new LinkedHashMap<>();
        final Map<UUID,Long> requests = new HashMap<>();
        boolean expired;

        synchronized void reserve(UUID request) {
            if (expired) throw new ApiException(ErrorCode.AUTH_REQUIRED);
            long now = System.nanoTime();
            requests.values().removeIf(end -> now - end >= 0);
            if (requests.size() >= 256) throw new ApiException(ErrorCode.AI_BUSY);
            if (requests.putIfAbsent(request, now + TimeUnit.MINUTES.toNanos(30)) != null)
                throw new ApiException(ErrorCode.REQUEST_CONFLICT);
        }

        @Override public synchronized void valueUnbound(HttpSessionBindingEvent event) {
            expired = true;
            for (var chat : chats.values()) {
                var active = chat.active;
                if (active != null) active.stop("session_expired");
            }
            chats.clear();
        }
    }

    private static Conversations conversations(HttpSession session) {
        synchronized (WebUtils.getSessionMutex(session)) {
            String key = Conversations.class.getName();
            if (session.getAttribute(key) instanceof Conversations state) return state;
            var state = new Conversations();
            session.setAttribute(key, state);
            return state;
        }
    }

    private static void local(HttpServletRequest request, HttpServletResponse response) throws IOException {
        response.setHeader("Cache-Control", "no-store");
        if (!InetAddress.getByName(request.getRemoteAddr()).isLoopbackAddress())
            throw new ApiException(ErrorCode.AI_LOCAL_ONLY);
    }

    private JsonNode read(HttpServletRequest request, int limit) throws IOException {
        byte[] data = request.getInputStream().readNBytes(limit + 1);
        if (data.length > limit) throw invalid();
        try {
            var result = json.readTree(data);
            if (result == null || !result.isObject()) throw invalid();
            return result;
        } catch (com.fasterxml.jackson.core.JsonProcessingException ex) { throw invalid(); }
    }

    private static ApiException invalid() { return new ApiException(ErrorCode.VALIDATION_FAILED); }
    private static UUID uuid(String id) {
        if (id == null || !id.matches("[a-f0-9]{8}-(?:[a-f0-9]{4}-){3}[a-f0-9]{12}")) throw invalid();
        return UUID.fromString(id);
    }

    @PostMapping(path="/turns", consumes="application/json")
    void turn(HttpServletRequest request, HttpServletResponse response) throws IOException {
        local(request, response);
        SameOrigin.require(request);
        var body = read(request, 8192);
        body.fieldNames().forEachRemaining(k -> {
            if (!Set.of("requestId", "conversationId", "message", "routeVersion").contains(k)) throw invalid();
        });
        var requestId = uuid(body.path("requestId").textValue());
        var id = body.hasNonNull("conversationId") ? uuid(body.get("conversationId").textValue()) : null;
        var version = body.path("routeVersion");
        if (!version.isIntegralNumber() || !version.canConvertToLong() || version.longValue() < 0) throw invalid();
        var message = Params.requireText(Params.trimUnicodeWhitespace(body.path("message").textValue()), "message", 1000);
        if (!model.configured()) throw new ApiException(ErrorCode.AI_NOT_CONFIGURED);
        String owner = SessionAccess.requestOwner(request);
        var session = request.getSession(false);
        var state = conversations(session);
        Conversation chat;
        AgentTurn turn;
        synchronized (state) {
            chat = id == null ? new Conversation() : state.chats.get(id);
            if (chat == null) throw new ApiException(ErrorCode.NOT_FOUND);
            if (chat.active != null) throw new ApiException(ErrorCode.REQUEST_CONFLICT);
            state.reserve(requestId);
            turn = new AgentTurn(requestId, chat.id, version.longValue(), owner, session, json, response.getOutputStream());
            if (!processes.tryAcquire()) throw new ApiException(ErrorCode.AI_BUSY);
            if (state.chats.size() >= 8 && id == null)
                state.chats.values().stream().filter(c -> c.active == null).findFirst().ifPresent(c -> state.chats.remove(c.id));
            chat.active = turn;
            state.chats.put(chat.id, chat);
        }
        ScheduledFuture<?> alarm = null, heartbeat = null;
        try {
            alarm = timer.schedule(() -> turn.stop("time_budget"), 75, TimeUnit.SECONDS);
            String origin = "http://127.0.0.1:" + request.getLocalPort();
            turn.check();
            try (var rpc = manager.start(origin, turn.token, AgentModel.MODEL)) {
                turn.attach(rpc);
                response.setContentType("application/x-ndjson;charset=UTF-8");
                turn.emit("started", json.createObjectNode());
                heartbeat = timer.scheduleWithFixedDelay(() -> turn.emit("progress",
                        json.createObjectNode().put("message", "仍在核对本轮请求…")), 5, 5, TimeUnit.SECONDS);
                running.put(turn.token, turn);
                var input = json.createObjectNode().put("today", LocalDate.now(ZoneId.of("Asia/Shanghai")).toString())
                        .put("message", message);
                input.set("history", json.valueToTree(chat.history));
                turn.emit("progress", json.createObjectNode().put("message", "正在核对出行条件…"));
                String raw = rpc.prompt(json.writeValueAsString(input), turn::event);
                running.remove(turn.token);
                turn.check();
                var result = AgentResult.resolve(json, raw, turn.batch());
                if (result.has("datasetVersion")) {
                    railway.verifyVersion(result.path("datasetVersion").asText());
                    var now = java.time.OffsetDateTime.now(ZoneId.of("Asia/Shanghai"));
                    if (!AgentResult.fresh(result, now)) {
                        turn.stop("expired");
                        AgentResult.failure(json, turn);
                        return;
                    }
                    result.put("serverTime", now.toString());
                }
                // The assistant's deltas are untrusted JSON. Only stream text resolved from a verified action.
                turn.emit("text", json.createObjectNode().put("text", result.get("reply").textValue()));
                turn.emit("result", result);
                chat.history.add(Map.of("message", message, "reply", result.get("reply").asText()));
                if (chat.history.size() > 8) chat.history.removeFirst();
            }
        } catch (UncheckedIOException disconnected) {
            turn.stop("disconnected");
        } catch (IOException | RuntimeException ex) {
            if (!response.isCommitted()) throw new ApiException(ErrorCode.AI_NOT_CONFIGURED, "规划师暂不可用，请使用手动查车");
            if (ex instanceof ApiException error && error.code() == ErrorCode.DATASET_NOT_ACTIVE) turn.stop("dataset_changed");
            if (!"disconnected".equals(turn.reason())) {
                try { AgentResult.failure(json, turn); } catch (UncheckedIOException ignored) {}
            }
        } finally {
            running.remove(turn.token);
            if (alarm != null) alarm.cancel(false);
            if (heartbeat != null) heartbeat.cancel(false);
            turn.stop("finished");
            chat.active = null;
            processes.release();
        }
    }

    @DeleteMapping("/turns/{requestId}")
    void cancel(@PathVariable String requestId, HttpServletRequest request, HttpServletResponse response) throws IOException {
        local(request, response);
        SameOrigin.require(request);
        UUID id = uuid(requestId);
        var state = conversations(request.getSession());
        synchronized (state) {
            if (!state.requests.containsKey(id)) state.reserve(id);
            for (var chat : state.chats.values()) {
                var active = chat.active;
                if (active != null && id.equals(active.requestId)) active.stop("user_cancelled");
            }
        }
        response.setStatus(204);
    }

    private AgentTurn authenticate(HttpServletRequest request, HttpServletResponse response) throws IOException {
        local(request, response);
        String auth = request.getHeader("Authorization");
        var turn = auth != null && auth.startsWith("Bearer ") ? running.get(auth.substring(7)) : null;
        if (turn == null || request.getHeader("Cookie") != null || request.getHeader("Origin") != null)
            throw new ApiException(ErrorCode.AI_TOOL_NOT_ALLOWED);
        turn.check();
        return turn;
    }

    @PostMapping(path="/model/chat/completions", consumes="application/json")
    void relay(HttpServletRequest request, HttpServletResponse response) throws IOException {
        var turn = authenticate(request, response);
        model.relay(turn, read(request, 131072), response);
    }

    @PostMapping(path="/tools/{name}", consumes="application/json")
    Object tool(@PathVariable String name, HttpServletRequest request, HttpServletResponse response) throws IOException {
        var turn = authenticate(request, response);
        var body = read(request, 8192);
        if (body.size() != 2 || !body.path("callId").isTextual() || !body.path("args").isObject()) throw invalid();
        String id = body.get("callId").textValue();
        turn.beginTool(name, id, body.get("args"));
        var event = json.createObjectNode().put("callId", id).put("name", name);
        turn.emit("tool", event.put("phase", "start"));
        try {
            JsonNode data = json.valueToTree(railway.execute(name, body.get("args"), turn::check, turn.dataset()));
            turn.receipt(name, data);
            String outcome = data.path("status").asText("OK");
            turn.emit("tool", event.put("phase", "end").put("outcome", outcome));
            return Map.of("callId", id, "outcome", outcome, "data", AgentResult.summary(data));
        } catch (RuntimeException ex) {
            turn.stop(ex instanceof ApiException error && error.code() == ErrorCode.DATASET_NOT_ACTIVE
                    ? "dataset_changed" : "tool_failure");
            throw new ApiException(ErrorCode.AI_UNAVAILABLE);
        }
    }
}
