package com.railflow.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.railflow.auth.SessionAccess;
import com.railflow.common.ApiException;
import com.railflow.common.ErrorCode;
import com.railflow.common.ModelSlots;
import com.railflow.rail.AgentRailService;
import com.sun.net.httpserver.HttpServer;
import java.io.*;
import java.net.InetSocketAddress;
import java.net.URI;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.*;
import org.springframework.mock.web.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@Timeout(12)
class AgentBoundaryTest {
    private final ObjectMapper json = new ObjectMapper();
    private final MockHttpSession session = new MockHttpSession();
    private final PiProcessManager manager = mock(PiProcessManager.class);
    private final AgentRailService rail = mock(AgentRailService.class);
    private final AgentController controller = new AgentController(json, new AgentModel(json,"fixture-key"), manager, rail, new ChatHistory(null,null),null);
    private final UUID id = UUID.randomUUID();
    private final String body = "{\"message\":\"厦门到杭州\",\"routeVersion\":1,\"requestId\":\""+id+"\"}";

    @AfterEach void stop() { controller.shutdown(); }

    MockHttpServletRequest request(String text) {
        var req = new MockHttpServletRequest();
        req.setSession(session);
        req.addHeader("Origin","http://localhost");
        req.setContent(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return req;
    }

    AgentTurn turn(OutputStream output) {
        return new AgentTurn(id, UUID.randomUUID(),1,SessionAccess.sessionOwner(session),session,json,output);
    }

    @Test void rejectsOriginSpoofingCallbackForgeryAndCancellationBeforeStart() throws Exception {
        var response = new MockHttpServletResponse();
        var bad = request(body);
        bad.removeHeader("Origin");
        assertEquals(ErrorCode.FORBIDDEN, assertThrows(ApiException.class,() -> controller.turn(bad,response)).code());
        var remote = request(body);
        remote.setRemoteAddr("192.0.2.1");
        assertEquals(ErrorCode.AI_LOCAL_ONLY, assertThrows(ApiException.class,() -> controller.turn(remote,response)).code());
        assertThrows(ApiException.class, () -> controller.tool("search_city",request(body),response));
        assertThrows(ApiException.class, () -> controller.relay(request(body),response));
        for (String invalid : new String[]{body+body, body.replace("{","{\"args\":{},"),body.replace("{","{\"routeVersion\":1,"),
                body.replace("厦门到杭州","　"),body.replace("厦门到杭州","a".repeat(1001)),body.replace("1,","1.0,")})
            assertEquals(ErrorCode.VALIDATION_FAILED, assertThrows(ApiException.class,() -> controller.turn(request(invalid),response)).code());
        for (int i=0;i<2;i++) controller.cancel(id.toString(),request(""),response);
        assertEquals(204,response.getStatus());
        assertEquals(ErrorCode.REQUEST_CONFLICT,assertThrows(ApiException.class,()->controller.turn(request(body),response)).code());
        verifyNoInteractions(rail,manager);
    }

    @Test void credentialRevocationAndBudgetsFailClosed() throws Exception {
        var turn = turn(OutputStream.nullOutputStream());
        Runnable cancel = mock(Runnable.class);
        turn.beginModel(100,cancel);
        turn.endModel(cancel);
        for (int n=0;n<5;n++) {
            String call = "call"+n;
            turn.event(json.createObjectNode().put("type","tool_execution_start").put("toolCallId",call).put("toolName","search_city"));
            turn.beginTool("search_city",call,json.createObjectNode());
            assertThrows(ApiException.class,()->turn.beginTool("search_city",call,json.createObjectNode()));
        }
        assertThrows(ApiException.class,()->turn.beginModel(100,cancel));
        assertEquals("call_budget",turn.reason());
        var over = turn(OutputStream.nullOutputStream());
        assertThrows(ApiException.class,()->over.beginModel(131073,cancel));
        assertEquals("token_budget",over.reason());
        var scoped = turn(OutputStream.nullOutputStream());
        scoped.beginModel(1,cancel);
        session.invalidate();
        assertThrows(ApiException.class,scoped::check);
        verify(cancel).run();
        assertEquals("session_expired",scoped.reason());
    }

    @Test void outputFailureRevokesFurtherDispatch() {
        var turn = turn(new OutputStream() { public void write(int b) throws IOException {throw new IOException();} });
        assertThrows(UncheckedIOException.class, () -> turn.emit("progress",json.createObjectNode()));
        assertThrows(ApiException.class,()->turn.beginModel(1,()->{}));
        assertEquals("disconnected",turn.reason());
    }

    @Test void rejectExpiredOrPreviousBeijingDayEvenWhenModelSelectedTheId() throws Exception {
        var item = json.readTree("""
                {"candidates":[{"plan":{"trains":[{"tickets":{"queriedAt":"2026-12-27T15:59:45Z"}}]}}]}
                """);
        var stamp = java.time.OffsetDateTime.parse("2026-12-27T23:59:45+08:00");
        assertTrue(AgentResult.fresh(item, stamp.plusSeconds(14)));
        assertFalse(AgentResult.fresh(item, stamp.plusSeconds(15)));
        ((com.fasterxml.jackson.databind.node.ObjectNode)item.at("/candidates/0/plan/trains/0/tickets"))
                .put("queriedAt",stamp.minusSeconds(30).toString());
        assertTrue(AgentResult.fresh(item, stamp.minusSeconds(1)));
        assertFalse(AgentResult.fresh(item, stamp));
    }

    @Test void onlyCurrentVerifiedReferencesCanProduceAResult() throws Exception {
        var batch = json.readTree("""
                {"status":"MATCHED","candidates":[{"id":"local","plan":{"status":"MATCHED"}}]}
                """);
        var memory=new TripMemory(json,"{}",1);
        memory.apply(json.createObjectNode());
        for (String invalid : new String[]{"[\"invented\"]","[\"local\",\"local\"]","[]","[1]","[\"local\"],\"price\":0"})
            assertThrows(ApiException.class,()->AgentResult.resolve(json,(com.fasterxml.jackson.databind.node.ObjectNode)
                    json.readTree("{\"reply\":\"请看方案\",\"candidateIds\":"+invalid+"}"),batch,memory));
        var failure = json.readTree("""
                {"status":"UPSTREAM_ERROR","candidates":[{"plan":{"status":"UPSTREAM_ERROR","reason":"QUOTA","trains":[{}]}}]}
                """);
        var out = AgentResult.resolve(json,json.createObjectNode().put("reply","建议稍后再试。"),failure,memory);
        assertTrue(out.path("reply").asText().contains("额度"));
        assertEquals(1,out.path("candidates").size());
        var turn = turn(OutputStream.nullOutputStream());
        turn.receipt("search_city",json.createObjectNode().put("datasetVersion","a"));
        assertThrows(ApiException.class,()->turn.receipt("search_station",json.createObjectNode().put("datasetVersion","b")));
        assertEquals("dataset_changed",turn.reason());
    }

    @Test void proseCannotInventFaresOrReceiptAndComparisonsUseOnlyCompleteFares() throws Exception {
        var memory = new TripMemory(json,"{}",1);
        memory.apply(json.createObjectNode());
        for (String claim:java.util.List.of("G5204 全程 19 元","有票","全网最低","已保存","剩余三张","Ｇ１２３",
                "这班车票很充足，要选它吗？","这趟车比其他方案便宜，要选它吗？","要选票量充足的这班车吗？","要选比其他方案便宜的这班车吗？",
                "要选余票很多的这班车吗？","要选更舒适的该趟列车吗？","车票都卖完了要换日期吗？",
                "二等座已经卖光了，首选方案最划算。","这班列车座席全部订满。","建议选第二个，因为更省钱。","建议选早班，商务座还剩很多空位。"))
            assertThrows(ApiException.class,()->AgentResult.resolve(json,json.createObjectNode().put("reply",claim),null,memory));
        assertThrows(ApiException.class,()->memory.apply(json.readTree("{\"changes\":{\"pending\":\"G5204 有票，19 元\"}}")));
        assertThrows(ApiException.class,()->memory.apply(json.readTree("{\"reply\":\"请核对条件。\",\"changes\":{\"constraints\":\"这班车票很充足\"}}")));
        var question=AgentResult.resolve(json,json.createObjectNode().put("reply","请问有几张票？"),null,memory);
        assertTrue(question.path("reply").asText().endsWith("？"));
        assertTrue(AgentResult.resolve(json,json.createObjectNode().put("reply","请问，福州之后想去哪？"),null,memory).has("reply"));
        var answer=json.createObjectNode().put("reply","同席别比较更适合控制开销。").put("compareSeat","二等座");
        answer.putArray("candidateIds").add("c").add("a").add("b");
        var batch=json.readTree("""
          {"status":"MATCHED","candidates":[
          {"id":"a","plan":{"status":"MATCHED"},"fares":[{"seatType":"二等座","total":"10.00","missingPrices":0}]},
          {"id":"b","plan":{"status":"MATCHED"},"fares":[{"seatType":"二等座","knownSubtotal":"1.00","missingPrices":1}]},
          {"id":"c","plan":{"status":"MATCHED"},"fares":[{"seatType":"二等座","total":"14.00","missingPrices":0}]}]}
          """);
        var result=AgentResult.resolve(json,answer,batch,memory);
        assertEquals("c",result.at("/candidates/0/id").asText());
        assertTrue(result.get("reply").asText().contains("方案 2") && result.get("reply").asText().contains("10.00"));
        var withComparison=(com.fasterxml.jackson.databind.node.ObjectNode)batch.deepCopy();
        withComparison.set("compareSeat",answer.remove("compareSeat"));
        assertEquals(result,AgentResult.resolve(json,answer,withComparison,memory));
        assertFalse(memory.current().has("seatType"));
        answer.put("compareSeat","二等座");
        answer.put("receipt","forged");
        assertThrows(ApiException.class,()->AgentResult.resolve(json,answer,batch,memory));
        answer.remove("receipt");
        memory.apply(json.readTree("{\"changes\":{\"budget\":\"9.00\",\"destination\":\"广元市\",\"toStation\":\"广元站\",\"constraints\":\"仅直达\"}}"));
        assertThrows(ApiException.class,()->AgentResult.resolve(json,answer,batch,memory));
        answer.remove(java.util.List.of("compareSeat","candidateIds"));
        var noMatch=AgentResult.resolve(json,answer,batch,memory);
        assertTrue(noMatch.path("candidates").isEmpty());
        assertTrue(noMatch.path("reply").asText().contains("预算内"));
        assertEquals("9.00",memory.current().path("budget").asText());
        memory.apply(json.readTree("{\"changes\":{\"budget\":\"10.00\"}}"));
        assertThrows(ApiException.class,()->AgentResult.resolve(json,answer,batch,memory));
        answer.putArray("candidateIds").add("a");
        assertEquals(1,AgentResult.resolve(json,answer,batch,memory).path("candidates").size());
        answer.putArray("candidateIds").add("b");
        assertThrows(ApiException.class,()->AgentResult.resolve(json,answer,batch,memory));
    }

    @Test void independentQueriesCanUseVerifiedDirectoryWithoutForcedStationCall() throws Exception {
        var turn=turn(OutputStream.nullOutputStream());
        for (var id:java.util.List.of("first","alternative")) {
            turn.event(json.createObjectNode().put("type","tool_execution_start").put("toolCallId",id).put("toolName","search_trains"));
            turn.beginTool("search_trains",id,json.createObjectNode());
            turn.receipt("search_trains",json.createObjectNode().put("datasetVersion","sample").put("receipt",id)
                    .put("status",id.equals("first") ? "NO_MATCH" : "MATCHED"));
        }
        assertThrows(ApiException.class,()->turn.batch(json.createObjectNode()));
        assertEquals("MATCHED",turn.batch(json.createObjectNode().put("receipt","alternative")).get("status").textValue());
    }

    @Test void shortReferencesRemainScopedAndDoNotExpandTheRequestedCount() throws Exception {
        var turn=turn(OutputStream.nullOutputStream());
        var memory=new TripMemory(json,"{}",1);
        memory.apply(json.createObjectNode());
        var batch=(com.fasterxml.jackson.databind.node.ObjectNode)json.readTree("""
            {"datasetVersion":"test","status":"MATCHED","candidates":[
              {"id":"abc","plan":{"status":"MATCHED"}}, {"id":"def","plan":{"status":"MATCHED"}}]}
            """);
        turn.register(batch,json.createObjectNode(),1);
        var view=AgentResult.summary(batch);
        assertEquals("R1-2",view.at("/candidates/1/id").asText());
        assertFalse(view.toString().contains("def"));
        var answer=json.createObjectNode().put("reply","请核对行程。").put("receipt","R1");
        var ids=answer.putArray("candidateIds").add("R1-2").add("R1-1");
        var out=AgentResult.resolve(json,answer,turn.batch(answer),memory);
        assertEquals(1,out.path("candidates").size());
        assertEquals("def",out.at("/candidates/0/id").asText());
        ids.add("R2-1");
        assertEquals("receipt.candidate",assertThrows(AgentRejection.class,()->AgentResult.resolve(json,answer,batch,memory)).checkpoint);
        answer.put("receipt","bad-secret");
        assertEquals("receipt.unknown",assertThrows(AgentRejection.class,()->turn.batch(answer)).checkpoint);
        assertFalse(turn.duplicate("search_city",json.readTree("{\"queries\":[\"厦门\"]}")));
        assertTrue(turn.duplicate("search_city",json.readTree("{\"queries\":[\"厦门\"]}")));
        assertFalse(turn.duplicate("search_station",json.readTree("{\"queries\":[\"厦门\"]}")));
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans={false,true})
    void incompleteQuerySpendsToolBudgetButNeverCallsRailway(boolean dated) throws Exception {
        var rpc=mock(PiRpcClient.class);
        var capability=new AtomicReference<String>();
        when(manager.start(anyString(),anyString(),anyString())).thenAnswer(inv->{capability.set(inv.getArgument(1));return rpc;});
        when(rpc.prompt(anyString(),any())).thenAnswer(inv->{
            java.util.function.Consumer<JsonNode> events=inv.getArgument(1);
            events.accept(json.createObjectNode().put("type","tool_execution_start").put("toolCallId","test").put("toolName","search_trains"));
            var callback=request("""
                    {"callId":"test","args":{"travelDate":"2026-12-29","nodes":[{"cityId":"A"},{"cityId":"B","stayDays":2}]}}
                    """);
            callback.removeHeader("Origin");
            callback.addHeader("Authorization","Bearer "+capability.get());
            JsonNode result=json.valueToTree(controller.tool("search_trains",callback,new MockHttpServletResponse()));
            assertEquals(dated ? "DESTINATION_REQUIRED" : "DATE_REQUIRED",result.path("outcome").asText());
            assertFalse(result.path("data").has("receipt"));
            return dated ? "{\"changes\":{\"pending\":\"destination\"}}" : "{\"changes\":{\"pending\":\"travelDate\"}}";
        });
        var response=new MockHttpServletResponse();
        controller.turn(request(body.replace("厦门到杭州",(dated ? "2026年12月29日" : "")+"厦门出发，杭州停两天")),response);
        assertTrue(response.getContentAsString().contains("\"type\":\"result\""));
        verifyNoInteractions(rail);
    }

    @Test void sameSessionSingleFlightAndOnlyItsCancellationStopsTheProcess() throws Exception {
        var rpc = mock(PiRpcClient.class);
        var started = new CountDownLatch(1);
        var aborted = new CountDownLatch(1);
        var key = new AtomicReference<String>();
        when(manager.start(anyString(), anyString(), anyString())).thenAnswer(inv->{key.set(inv.getArgument(1));return rpc;});
        when(rpc.prompt(anyString(),any())).thenAnswer(inv->{
            started.countDown();
            assertTrue(aborted.await(5,TimeUnit.SECONDS));
            return "{\"reply\":\"准备哪天动身？\"}";
        });
        doAnswer(inv->{aborted.countDown(); return null;}).when(rpc).abort();
        var response = new MockHttpServletResponse();
        var pending = CompletableFuture.runAsync(()->{
            try { controller.turn(request(body),response); } catch(IOException ex){throw new UncheckedIOException(ex);}
        });
        assertTrue(started.await(4,TimeUnit.SECONDS));
        var chat = json.readTree(response.getContentAsByteArray()).path("conversationId").textValue();
        var follow = body.replace("{","{\"baseVersion\":2,\"conversationId\":\""+chat+"\",").replace(id.toString(),UUID.randomUUID().toString());
        var other = request(follow);
        other.setSession(new MockHttpSession());
        assertEquals(ErrorCode.NOT_FOUND,assertThrows(ApiException.class,()->controller.turn(other,new MockHttpServletResponse())).code());
        controller.cancel(id.toString(),other,new MockHttpServletResponse());
        verify(rpc,never()).abort();
        assertEquals(ErrorCode.REQUEST_CONFLICT,assertThrows(ApiException.class,()->controller.turn(request(follow),new MockHttpServletResponse())).code());
        controller.cancel(id.toString(),request(""),new MockHttpServletResponse());
        pending.get(2,TimeUnit.SECONDS);
        var stream = response.getContentAsString();
        assertTrue(stream.contains("\"cancelled\""));
        assertFalse(stream.contains("\"result\"") || stream.contains(key.get()));
        var callback = request("{}");
        callback.removeHeader("Origin");
        callback.addHeader("Authorization","Bearer "+key.get());
        assertThrows(ApiException.class,()->controller.tool("search_city",callback,new MockHttpServletResponse()));
        verifyNoInteractions(rail);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans={true,false})
    void cancellingBeforeHeadersDoesNotFreeEitherSlotEarly(boolean interrupt) throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        var entered = new CountDownLatch(1);
        var finish = new CountDownLatch(1);
        server.createContext("/",exchange -> {
            try(exchange) {
                exchange.getRequestBody().readAllBytes(); entered.countDown();
                finish.await(6,TimeUnit.SECONDS);
                exchange.sendResponseHeaders(200,-1);
            } catch(InterruptedException ex) { Thread.currentThread().interrupt(); }
        });
        server.start();
        try (var other = ModelSlots.acquire()) {
            var model = new AgentModel(json,"fixture-key", URI.create("http://127.0.0.1:"+server.getAddress().getPort()));
            var turn = turn(OutputStream.nullOutputStream());
            JsonNode input = json.readTree("""
                    {"model":"deepseek-flash","messages":[{"role":"system","content":"test"},{}],"tools":[
                    {"type":"function","function":{"name":"search_city"}},
                    {"type":"function","function":{"name":"search_station"}},
                    {"type":"function","function":{"name":"search_trains"}}]}
                    """);
            var pending = new FutureTask<>(()->assertThrows(ApiException.class,()->model.relay(turn,input,new MockHttpServletResponse())));
            var worker = new Thread(pending);
            worker.start();
            assertTrue(entered.await(3,TimeUnit.SECONDS));
            if (interrupt) worker.interrupt(); else turn.stop("user_cancelled");
            assertThrows(TimeoutException.class,()->pending.get(100,TimeUnit.MILLISECONDS));
            assertEquals(ErrorCode.AI_BUSY,assertThrows(ApiException.class,ModelSlots::acquire).code());
            finish.countDown();
            pending.get(3,TimeUnit.SECONDS);
            try (var released = ModelSlots.acquire()) { assertEquals(interrupt ? "model_unavailable" : "user_cancelled",turn.reason()); }
        } finally { finish.countDown(); server.stop(0); }
    }
}
