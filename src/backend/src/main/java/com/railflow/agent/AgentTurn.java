package com.railflow.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.railflow.auth.SessionAccess;
import com.railflow.common.ApiException;
import com.railflow.common.ErrorCode;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.HashSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/** A one-turn capability. Neither browser IDs nor a loopback address grant tool access. */
final class AgentTurn {
    static final Set<String> TOOLS = Set.of("search_city", "search_station", "search_trains");
    final String token = UUID.randomUUID().toString() + UUID.randomUUID();
    final UUID requestId, conversationId;
    final long version;
    final String owner;
    final HttpSession session;
    private final long deadline = System.nanoTime() + Duration.ofSeconds(75).toNanos();
    private final ObjectMapper json;
    private final OutputStream out;
    private final Set<String> calls = new HashSet<>();
    private final Map<String,String> started = new HashMap<>();
    private final Set<String> cities = new HashSet<>();
    private final Map<String,String> stations = new HashMap<>();
    private final Set<String> completed = new HashSet<>();
    private int dispatched, inputBytes;
    private String dataset;
    private JsonNode batch;
    private final AtomicReference<String> stopped = new AtomicReference<>();
    private final AtomicReference<Runnable> cancelModel = new AtomicReference<>();
    private volatile PiRpcClient client;
    private boolean terminal;
    private boolean querying;

    AgentTurn(UUID requestId, UUID conversationId, long version, String owner, HttpSession session,
              ObjectMapper json, OutputStream out) {
        this.requestId = requestId;
        this.conversationId = conversationId;
        this.version = version;
        this.owner = owner;
        this.session = session;
        this.json = json;
        this.out = out;
    }

    String reason() { return stopped.get(); }

    void attach(PiRpcClient rpc) {
        client = rpc;
        check();
    }

    void stop(String reason) {
        if (!stopped.compareAndSet(null, reason)) return;
        var cancel = cancelModel.getAndSet(null);
        if (cancel != null) cancel.run();
        var rpc = client;
        if (rpc != null) rpc.abort();
    }

    void check() {
        if (System.nanoTime() - deadline >= 0) stop("time_budget");
        try {
            session.getCreationTime();
            if (!owner.equals(SessionAccess.sessionOwner(session))) stop("session_expired");
        }
        catch (IllegalStateException expired) { stop("session_expired"); }
        if (reason() != null) throw new ApiException(ErrorCode.AI_TOOL_NOT_ALLOWED);
    }

    private void dispatch() {
        check();
        if (dispatched >= 6) {
            stop("call_budget");
            throw new ApiException(ErrorCode.AI_TOOL_NOT_ALLOWED);
        }
        dispatched++;
    }

    synchronized void beginModel(int bytes, Runnable cancel) {
        if (cancelModel.get() != null) throw new ApiException(ErrorCode.AI_BUSY);
        // UTF-8 bytes conservatively bound byte-pair input tokens, including repeated history.
        if (bytes > 131072 - inputBytes) {
            stop("token_budget");
            throw new ApiException(ErrorCode.AI_TOOL_NOT_ALLOWED);
        }
        dispatch();
        inputBytes += bytes;
        cancelModel.set(cancel);
    }

    void endModel(Runnable cancel) { cancelModel.compareAndSet(cancel, null); }

    synchronized void event(JsonNode event) {
        check();
        if ("tool_execution_start".equals(event.path("type").textValue())) {
            started.put(event.path("toolCallId").asText(), event.path("toolName").asText());
            notifyAll();
        }
    }

    synchronized void beginTool(String name, String id, JsonNode args) {
        check();
        if (!TOOLS.contains(name) || !id.matches("[a-zA-Z0-9_.:|-]{1,160}") || calls.contains(id))
            throw new ApiException(ErrorCode.AI_TOOL_NOT_ALLOWED);
        // HTTP and RPC use independent transports; the loopback call may win the race.
        long until = System.nanoTime() + Duration.ofSeconds(1).toNanos();
        while (!started.containsKey(id) && System.nanoTime() < until) {
            try { wait(50); } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new ApiException(ErrorCode.AI_TOOL_NOT_ALLOWED);
            }
            check();
        }
        if (!started.remove(id, name)) throw new ApiException(ErrorCode.AI_TOOL_NOT_ALLOWED);
        if (name.equals("search_trains")) {
            if (!completed.containsAll(Set.of("search_city", "search_station")) || querying)
                throw new ApiException(ErrorCode.AI_TOOL_NOT_ALLOWED);
            for (var node : args.path("nodes")) {
                String city = node.path("cityId").asText();
                if (!cities.contains(city)) throw new ApiException(ErrorCode.AI_TOOL_NOT_ALLOWED);
                for (String field : Set.of("arrivalStopId", "departureStopId"))
                    if (node.has(field) && !city.equals(stations.get(node.path(field).asText())))
                        throw new ApiException(ErrorCode.AI_TOOL_NOT_ALLOWED);
            }
            querying = true;
        }
        calls.add(id);
        dispatch();
    }

    synchronized void receipt(String name, JsonNode result) {
        check();
        String version = result.path("datasetVersion").asText("");
        if (version.isBlank() || dataset != null && !dataset.equals(version)) {
            stop("dataset_changed");
            throw new ApiException(ErrorCode.DATASET_NOT_ACTIVE);
        }
        dataset = version;
        completed.add(name);
        if (name.equals("search_trains")) batch = result;
        else for (var group : result.path("results")) for (var match : group.path("matches")) {
            String city = match.path("cityId").asText();
            if (name.equals("search_city")) cities.add(city);
            else stations.put(match.path("stopId").asText(), city);
        }
    }

    synchronized String dataset() { return dataset; }

    synchronized JsonNode batch() {
        return completed.containsAll(TOOLS) ? batch : null;
    }

    void emit(String type, ObjectNode data) {
        synchronized (out) {
            if (terminal) return;
            if (!type.equals("failed") && !type.equals("cancelled")) check();
            terminal = type.equals("failed") || type.equals("cancelled") || type.equals("result");
            data.put("type", type).put("requestId", requestId.toString())
                    .put("conversationId", conversationId.toString()).put("routeVersion", version);
            try {
                out.write(json.writeValueAsBytes(data));
                out.write('\n');
                out.flush();
            } catch (IOException ex) {
                stop("disconnected");
                throw new UncheckedIOException(ex);
            }
        }
    }
}
