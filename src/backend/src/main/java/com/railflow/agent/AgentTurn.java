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
    private final Map<String,JsonNode> batches = new java.util.LinkedHashMap<>();
    private final Map<String,Set<JsonNode>> queries = new HashMap<>();
    private JsonNode context;
    private int dispatched, models, inputBytes;
    private String dataset;
    private final AtomicReference<String> stopped = new AtomicReference<>();
    private final AtomicReference<Runnable> cancelModel = new AtomicReference<>();
    private volatile PiRpcClient client;
    private boolean terminal;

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

    synchronized void context(JsonNode input) { context = input; }

    synchronized int remaining() { return 6 - dispatched; }

    synchronized boolean hasDateSource() { return context!=null && TripMemory.hasDateSource(context); }
    synchronized boolean hasFocus() { return context!=null && context.at("/task/focusedPlan").isObject(); }

    synchronized boolean dateSupported(JsonNode day, JsonNode quote) {
        return TripMemory.dateSupported(context, day, quote);
    }

    synchronized String usage() {
        return "models=" + models + " tools=" + (dispatched - models) + " bytes=" + inputBytes + " batches=" + batches.size();
    }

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
        models++;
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
        // LiveDirect.Request.validate rechecks the actual city/station ownership in the pinned catalogue.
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
        if (name.equals("search_trains")) batches.put(result.path("receipt").asText(),result);
    }

    synchronized void register(ObjectNode batch, ObjectNode args, int limit) {
        String ref = "R" + (batches.size()+1);
        batch.put("receipt",ref);
        batch.set("query",args);
        batch.put("limit",limit);
        receipt("search_trains",batch);
    }

    synchronized boolean duplicate(String name, JsonNode args) {
        return !queries.computeIfAbsent(name, ignored -> new HashSet<>()).add(args);
    }

    synchronized String dataset() { return dataset; }

    synchronized JsonNode batch(JsonNode answer) {
        if (!answer.has("receipt") && batches.size()<2) return batches.values().stream().findFirst().orElse(null);
        var batch=batches.get(answer.path("receipt").textValue());
        if (batch==null) throw new AgentRejection(answer.has("receipt") ? "receipt.unknown" : "receipt.ambiguous");
        return batch;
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
