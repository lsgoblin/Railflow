package com.railflow.agent;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.railflow.auth.SameOrigin;
import com.railflow.common.ApiException;
import com.railflow.common.ErrorCode;
import com.railflow.common.Params;
import com.railflow.rail.AgentRailService;
import com.railflow.rail.AgentInventory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.annotation.PreDestroy;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.util.*;
import java.util.concurrent.*;
import org.springframework.context.annotation.Profile;
import org.springframework.web.bind.annotation.*;

@RestController
@Profile("web")
@RequestMapping("/api/agent")
class AgentController {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(AgentController.class);
    private final ObjectMapper json;
    private final AgentModel model;
    private final PiProcessManager manager;
    private final AgentRailService railway;
    private final ChatHistory history;
    private final AgentInventory inventory;
    private final Map<String, AgentTurn> running = new ConcurrentHashMap<>();
    private final Semaphore processes = new Semaphore(2);
    private final ScheduledThreadPoolExecutor timer = new ScheduledThreadPoolExecutor(2, r -> {
        var thread = new Thread(r, "agent-deadline");
        thread.setDaemon(true);
        return thread;
    });

    AgentController(ObjectMapper mapper, AgentModel model, PiProcessManager manager, AgentRailService railway, ChatHistory history, AgentInventory inventory) {
        json = mapper.copy().enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION);
        this.model = model;
        this.manager = manager;
        this.railway = railway;
        this.history = history;
        this.inventory = inventory;
        timer.setRemoveOnCancelPolicy(true);
    }

    @PreDestroy void shutdown() {
        running.values().forEach(turn -> turn.stop("shutdown"));
        timer.shutdownNow();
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

    private static long base(JsonNode body) {
        var v = body.path("baseVersion");
        if (!v.isIntegralNumber() || !v.canConvertToLong() || v.longValue()<1) throw invalid();
        return v.longValue();
    }

    @GetMapping("/chats")
    Object list(@RequestParam(defaultValue="") String q, @RequestParam(defaultValue="0") int offset,
                HttpServletRequest request, HttpServletResponse response) throws IOException {
        local(request,response);
        if (q.length()>100 || offset<0) throw invalid();
        var s = ChatHistory.scope(request);
        var rows = history.list(s,q.strip(),offset);
        return Map.of("items",rows.stream().limit(30).toList(),"more",rows.size()>30,"current",Objects.toString(s.current,""));
    }

    @GetMapping("/chats/{id}")
    Object open(@PathVariable String id, @RequestParam(required=false) Long before,
                HttpServletRequest request, HttpServletResponse response) throws IOException {
        local(request,response);
        var s = ChatHistory.scope(request);
        var page = history.page(s,uuid(id).toString(),before==null ? Long.MAX_VALUE : before);
        var body = json.createObjectNode().put("more",page.messages().size()>20).put("serverTime",System.currentTimeMillis());
        body.set("item",json.valueToTree(ChatHistory.item(page.chat())));
        body.set("task",new TripMemory(json,page.chat().memory(),page.chat().version()).trip().path("conditions"));
        var messages = body.putArray("messages");
        for (int i=Math.min(20,page.messages().size())-1;i>=0;i--) {
            var m = page.messages().get(i);
            var row = messages.addObject().put("seq",m.seq()).put("message",m.message()).put("reply",m.reply())
                    .put("outcome",m.outcome()).put("sentAt",m.sentAt());
            var result=(ObjectNode)json.readTree(m.evidence());
            AgentInventory.expose(result,java.time.OffsetDateTime.now(TripMemory.ZONE));
            row.set("result",result);
        }
        s.check();
        if (before==null) s.current = id;
        return body;
    }

    @PostMapping("/chats")
    Object create(HttpServletRequest request, HttpServletResponse response) throws IOException {
        local(request,response);
        SameOrigin.require(request);
        return history.create(ChatHistory.scope(request));
    }

    @PatchMapping(path="/chats/{id}",consumes="application/json")
    Object rename(@PathVariable String id, HttpServletRequest request, HttpServletResponse response) throws IOException {
        local(request,response);
        SameOrigin.require(request);
        var body = read(request,1024);
        var title = Params.requireText(Params.trimUnicodeWhitespace(body.path("title").textValue()),"title",80);
        if (body.size()!=2) throw invalid();
        return history.rename(ChatHistory.scope(request),uuid(id).toString(),base(body),title);
    }

    @DeleteMapping("/chats/{id}")
    void delete(@PathVariable String id, @RequestParam long baseVersion,
                HttpServletRequest request, HttpServletResponse response) throws IOException {
        local(request,response);
        SameOrigin.require(request);
        history.delete(ChatHistory.scope(request),uuid(id).toString(),baseVersion);
        response.setStatus(204);
    }

    private static Integer index(JsonNode body,String field) {
        if (!body.has(field)) return null;
        var v=body.get(field);
        if (!v.isIntegralNumber() || !v.canConvertToInt() || v.intValue()<0) throw invalid();
        return v.intValue();
    }

    @PostMapping(path="/chats/{id}/batches/{seq}/tickets",consumes="application/json")
    Object refresh(@PathVariable String id, @PathVariable long seq, HttpServletRequest request,
                   HttpServletResponse response) throws IOException {
        local(request,response);
        SameOrigin.require(request);
        var s=ChatHistory.scope(request);
        var body=read(request,1024);
        body.fieldNames().forEachRemaining(k -> {
            if (!Set.of("baseVersion","option","segment").contains(k)) throw invalid();
        });
        var m=history.evidence(s,uuid(id).toString(),base(body),seq);
        var result=(ObjectNode)json.readTree(m.evidence());
        if (result.path("batch").asLong()!=seq) throw invalid();
        var deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(75);
        inventory.refresh(result,index(body,"option"),index(body,"segment"),()->{
            history.checkRefresh(s,id,base(body));
            if (System.nanoTime()>=deadline) throw new ApiException(ErrorCode.AI_TIMEOUT);
        },java.time.OffsetDateTime.now(TripMemory.ZONE));
        AgentInventory.expose(result,java.time.OffsetDateTime.now(TripMemory.ZONE));
        var item=history.inventory(s,id,base(body),m,result.toString());
        result.set("item",json.valueToTree(item));
        return result;
    }

    @PostMapping(path="/turns", consumes="application/json")
    void turn(HttpServletRequest request, HttpServletResponse response) throws IOException {
        local(request, response);
        SameOrigin.require(request);
        var body = read(request, 8192);
        body.fieldNames().forEachRemaining(k -> {
            if (!Set.of("requestId", "conversationId", "baseVersion", "message", "routeVersion").contains(k)) throw invalid();
        });
        var requestId = uuid(body.path("requestId").textValue());
        var id = body.hasNonNull("conversationId") ? uuid(body.get("conversationId").textValue()) : null;
        var version = body.path("routeVersion");
        if (!version.isIntegralNumber() || !version.canConvertToLong() || version.longValue() < 0) throw invalid();
        var message = Params.requireText(Params.trimUnicodeWhitespace(body.path("message").textValue()), "message", 1000);
        if (!model.configured()) throw new ApiException(ErrorCode.AI_NOT_CONFIGURED);
        if (id==null && body.has("baseVersion")) throw invalid();
        Long expected = id == null ? null : base(body);
        var state = ChatHistory.scope(request);
        var turn = new AgentTurn(requestId,id==null ? UUID.randomUUID() : id,version.longValue(),state.owner,
                request.getSession(false),json,response.getOutputStream());
        if (!processes.tryAcquire()) throw new ApiException(ErrorCode.AI_BUSY);
        ChatHistory.Round round;
        try { round = history.begin(state,turn,expected,message); }
        catch (RuntimeException ex) { processes.release(); throw ex; }
        boolean saved = false;
        String stage = "pi.start";
        ScheduledFuture<?> alarm = null, heartbeat = null;
        try {
            alarm = timer.schedule(() -> turn.stop("time_budget"), 75, TimeUnit.SECONDS);
            String origin = "http://127.0.0.1:" + request.getLocalPort();
            turn.check();
            response.setContentType("application/x-ndjson;charset=UTF-8");
            turn.emit("started", json.createObjectNode().set("item",json.valueToTree(ChatHistory.item(round.chat()))));
            try (var rpc = manager.start(origin, turn.token, AgentModel.MODEL)) {
                turn.attach(rpc);
                heartbeat = timer.scheduleWithFixedDelay(() -> turn.emit("progress",
                        json.createObjectNode().put("message", "仍在核对本轮请求…")), 5, 5, TimeUnit.SECONDS);
                running.put(turn.token, turn);
                stage = "state.context";
                var memory = new TripMemory(json,round.chat().memory(),round.user().seq());
                var input = memory.input(json,round);
                turn.context(input);
                turn.emit("progress", json.createObjectNode().put("message", "正在核对出行条件…"));
                stage = "pi.rpc";
                String raw = rpc.prompt(json.writeValueAsString(input), turn::event);
                turn.check();
                stage = raw.stripLeading().startsWith("{") ? (raw.stripTrailing().endsWith("}") ? "model.json" : "model.incomplete") : "model.envelope";
                JsonNode answer;
                try { answer=json.readTree(raw); }
                catch (com.fasterxml.jackson.core.JsonProcessingException invalid) {
                    String problem=invalid.getOriginalMessage();
                    if (problem.startsWith("Duplicate field")) stage="model.duplicate";
                    else if (problem.startsWith("Illegal unquoted")) stage="model.newline";
                    else if (problem.startsWith("Unexpected character")) stage="model.delimiter";
                    throw invalid;
                }
                if (!(answer instanceof ObjectNode payload)) throw invalid();
                for (String optional:List.of("trip","changes","focus","missing","compareSeat","receipt","candidateIds","dateQuote"))
                    if (payload.path(optional).isNull()) payload.remove(optional);
                stage = "receipt.batch";
                var batch = turn.batch(payload);
                stage = "model.changes";
                if (batch!=null) memory.bindQuery(payload,batch,railway);
                memory.prepare(input,payload);
                memory.apply(answer);
                memory.checkSources(input,payload,batch);
                stage = "business.query";
                if (batch!=null) railway.verifyConditions(memory.current(),batch.path("query"),batch.path("datasetVersion").asText());
                stage = "model.result";
                var selection = AgentResult.select(json,payload,batch,memory);
                ObjectNode prose=payload;
                if (selection.highlight()>0 && turn.canExplain()) {
                    stage="model.explanation";
                    var brief=RailProse.brief(selection,memory.current(),message);
                    RailProse.contrast(brief,selection,input.path("task"));
                    turn.explain(brief.toString());
                    turn.emit("progress",json.createObjectNode().put("message","正在结合出行偏好说明取舍…"));
                    prose=RailProse.advice(json.readTree(rpc.prompt(turn.explanation(),turn::event)));
                }
                running.remove(turn.token);
                turn.check();
                var result=selection.finish(prose,memory.current());
                stage = "receipt.projection";
                if (result.has("datasetVersion")) {
                    railway.verifyVersion(result.path("datasetVersion").asText());
                    AgentInventory.expose(result,java.time.OffsetDateTime.now(TripMemory.ZONE));
                    if (!result.path("candidates").isEmpty()) result.put("batch",round.user().seq());
                }
                var omitted=result.remove("omittedClaim");
                stage = "state.commit";
                memory.remember(result);
                var item = history.finish(state,round,turn,"result",result.path("reply").asText(),result.toString(),memory.state.toString());
                saved = true;
                stage = omitted==null ? "delivered" : "delivered."+omitted.asText();
                result.set("task",memory.current());
                result.set("item",json.valueToTree(item));
                turn.emit("text", json.createObjectNode().put("text", result.get("reply").textValue()));
                turn.emit("result", result);
            }
        } catch (UncheckedIOException disconnected) {
            turn.stop("disconnected");
        } catch (IOException | RuntimeException ex) {
            if (ex instanceof AgentRejection rejection) stage = rejection.checkpoint;
            if (stage.equals("state.commit")) LOG.warn("Agent state.commit failed");
            if (ex instanceof ApiException error && error.code()==ErrorCode.CHAT_CONFLICT) turn.stop("conflict");
            if (!response.isCommitted()) throw new ApiException(ErrorCode.AI_NOT_CONFIGURED, "旅行智能体暂不可用，请使用手动查车");
            if (ex instanceof ApiException error && error.code() == ErrorCode.DATASET_NOT_ACTIVE) turn.stop("dataset_changed");
            if (!"disconnected".equals(turn.reason())) {
                try { AgentResult.failure(json, turn); } catch (UncheckedIOException ignored) {}
            }
        } finally {
            running.remove(turn.token);
            if (alarm != null) alarm.cancel(false);
            if (heartbeat != null) heartbeat.cancel(false);
            try {
                if (!saved && !state.expired && !"deleted".equals(turn.reason())) {
                    String reason = Objects.toString(turn.reason(),"invalid_response");
                    history.finish(state,round,turn,reason,AgentResult.message(reason),"{}",round.chat().memory());
                }
            } catch (RuntimeException ignored) {
                // Deleted, superseded or unavailable: the durable interruption is already safe to recover.
                LOG.warn("Agent state.interruption not committed");
            } finally {
                LOG.info("Agent turn outcome={} checkpoint={} {}", saved ? "result" : Objects.toString(turn.reason(),"invalid_response"), stage, turn.usage());
                turn.stop("finished");
                history.release(state,turn);
                processes.release();
            }
        }
    }

    @DeleteMapping("/turns/{requestId}")
    void cancel(@PathVariable String requestId, HttpServletRequest request, HttpServletResponse response) throws IOException {
        local(request, response);
        SameOrigin.require(request);
        UUID id = uuid(requestId);
        ChatHistory.scope(request).cancel(id);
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
            var args = (ObjectNode)body.get("args");
            int limit = 4;
            var selection=json.createObjectNode();
            if (name.equals("search_trains")) {
                for (String key:List.of("pricePreference","compareSeat","constraints")) {
                    var value=args.remove(key);
                    if (value==null) continue;
                    int max=switch (key) { case "compareSeat" -> 16; case "constraints" -> 160; default -> 100; };
                    if (!value.isTextual() || value.asText().isBlank() || value.asText().length()>max) throw invalid();
                    selection.set(key,value);
                }
                var quote = args.remove("dateQuote");
                if (!turn.dateSupported(args.path("travelDate"),quote))
                    return notice(turn,event,id,"DATE_REQUIRED");
                var nodes=args.path("nodes");
                if (nodes.isArray() && !nodes.isEmpty() && nodes.get(nodes.size()-1).has("stayDays"))
                    return notice(turn,event,id,"DESTINATION_REQUIRED");
                if (args.has("limit")) {
                    limit = index(args,"limit");
                    if (limit<1 || limit>4) throw invalid();
                    args.remove("limit");
                }
            }
            if (turn.duplicate(name,args)) return notice(turn,event,id,"ALREADY_REQUESTED");
            JsonNode data = json.valueToTree(railway.execute(name, args, turn::check, turn.dataset()));
            if (name.equals("search_trains")) {
                ((ObjectNode)data).setAll(selection);
                turn.register((ObjectNode)data,args,limit);
            }
            else turn.receipt(name, data);
            String outcome = data.path("status").asText("OK");
            turn.emit("tool", event.put("phase", "end").put("outcome", outcome));
            return Map.of("callId", id, "outcome", outcome, "data", AgentResult.summary(data));
        } catch (RuntimeException ex) {
            turn.stop(ex instanceof ApiException error ? switch (error.code()) {
                case DATASET_NOT_ACTIVE -> "dataset_changed";
                case VALIDATION_FAILED -> "tool_arguments";
                default -> "tool_failure";
            } : "tool_failure");
            throw new ApiException(ErrorCode.AI_UNAVAILABLE);
        }
    }

    private Object notice(AgentTurn turn,ObjectNode event,String id,String outcome) {
        turn.emit("tool",event.put("phase","end").put("outcome",outcome));
        return Map.of("callId",id,"outcome",outcome,"data",Map.of("status",outcome));
    }
}
