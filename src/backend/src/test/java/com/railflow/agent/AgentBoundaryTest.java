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
    private final AgentController controller = new AgentController(json, new AgentModel(json,"fixture-key"), manager, rail, new ChatHistory(null,null));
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
        for (String invalid : new String[]{"[\"invented\"]","[\"local\",\"local\"]","[]","[1]","[\"local\"],\"price\":0"})
            assertThrows(ApiException.class,()->AgentResult.resolve(json,"{\"action\":\"RECOMMEND\",\"candidateIds\":"+invalid+"}",batch));
        var failure = json.readTree("""
                {"status":"UPSTREAM_ERROR","candidates":[{"plan":{"status":"UPSTREAM_ERROR","reason":"QUOTA","trains":[{}]}}]}
                """);
        var out = AgentResult.resolve(json,"{\"action\":\"NO_RESULT\"}",failure);
        assertTrue(out.path("reply").asText().contains("额度"));
        assertEquals(1,out.path("candidates").size());
        var turn = turn(OutputStream.nullOutputStream());
        turn.receipt("search_city",json.createObjectNode().put("datasetVersion","a"));
        assertThrows(ApiException.class,()->turn.receipt("search_station",json.createObjectNode().put("datasetVersion","b")));
        assertEquals("dataset_changed",turn.reason());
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
            return "{\"action\":\"ASK_DATE\"}";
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
