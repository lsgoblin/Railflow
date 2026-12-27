package com.railflow.agent;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.railflow.rail.AgentRailService;
import com.sun.net.httpserver.HttpServer;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Installed Pi and real extension; both external services are substitutes. Never load cloud credentials. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT, properties={"server.address=127.0.0.1"})
@ActiveProfiles("web")
@EnabledIfEnvironmentVariable(named="RAILFLOW_TEST_PI", matches="1")
class AgentLoopTest {
    @LocalServerPort int port;
    @Autowired ObjectMapper json;
    @MockBean javax.sql.DataSource dataSource;
    @MockBean AgentModel provider;
    @MockBean AgentRailService railway;
    private final HttpClient browser = HttpClient.newBuilder().cookieHandler(new CookieManager(null, CookiePolicy.ACCEPT_ALL)).build();
    private final List<String> sent = new CopyOnWriteArrayList<>();
    private final String id = UUID.randomUUID().toString();

    private Map<String,Object> tool(int index, String name, String args) {
        return Map.of("type","function","id","probe_"+name,"index",index,"function",Map.of("name",name,"arguments",args));
    }

    private String response(int step) throws Exception {
        String query = "{\"queries\":[\"厦门\",\"福州\",\"杭州\"]}";
        var delta = switch (step) {
            case 1 -> Map.of("content", """
                    {"changes":{"origin":"厦门","destination":"杭州","via":[{"city":"福州","stayDays":2}],"pending":"出发日期"},"reply":"从厦门出发的日期定了吗？"}
                    """);
            case 2 -> Map.of("tool_calls", List.of(tool(0,"search_city",query),tool(1,"search_station",query)));
            case 3 -> Map.of("tool_calls", List.of(tool(0,"search_trains", """
                    {"travelDate":"2026-12-28","dateQuote":"2026年12月28日","pricePreference":"省钱","compareSeat":"二等座","constraints":"带老人","limit":1,"nodes":[{"cityId":"A"},{"cityId":"B","stayDays":2},{"cityId":"C"}]}
                    """)));
            case 4 -> Map.of("content", "{\"changes\":{\"travelDate\":\"2026-12-28\",\"pending\":null},\"reply\":\"可以先看看这些组合。\",\"receipt\":\"R1\",\"candidateIds\":[\"R1-1\"]}");
            case 5 -> Map.of("content", "{\"focus\":{\"batch\":4,\"number\":1}}");
            case 6 -> Map.of("content", "{\"reply\":\"行李多的话，先想好抵达后怎么去住处。\"}");
            default -> throw new AssertionError();
        };
        String finish = delta.containsKey("content") ? "stop" : "tool_calls";
        String data = json.writeValueAsString(Map.of("id","mock", "object","chat.completion.chunk", "choices",
                List.of(Map.of("index",0,"delta",delta,"finish_reason",finish))));
        return "data: "+data+"\n\ndata: [DONE]\n\n";
    }

    private JsonNode turn(String message, String conversation) throws Exception {
        String origin = "http://127.0.0.1:"+port;
        var body = json.createObjectNode().put("requestId", UUID.randomUUID().toString()).put("message",message).put("routeVersion",1);
        if (conversation != null) body.put("conversationId", conversation).put("baseVersion",sent.size()==1 ? 3 : 5);
        var request = HttpRequest.newBuilder(URI.create(origin+"/api/agent/turns"))
                .header("Origin",origin).header("Content-Type","application/json").timeout(Duration.ofSeconds(40))
                .POST(HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(body))).build();
        var result = browser.send(request,HttpResponse.BodyHandlers.ofString());
        assertEquals(200,result.statusCode(),result.body());
        var frames = result.body().lines().toList();
        var last = json.readTree(frames.get(frames.size()-1));
        assertEquals("result", last.path("type").textValue(),result.body());
        var safe = json.readTree(frames.stream().filter(line -> line.contains("\"type\":\"text\"")).findFirst().orElseThrow());
        assertEquals("text", safe.get("type").asText());
        assertEquals(last.get("reply"), safe.get("text"));
        assertFalse(result.body().contains("probe-only-key"));
        if (conversation != null) assertEquals(sent.size()==4 ? 6 : 0,frames.stream().filter(line -> line.contains("\"type\":\"tool\"")).count());
        return last;
    }

    @Test void realRpcAndExtensionsWithIsolatedProvider() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/mock", exchange -> {
            try (exchange) {
                sent.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                byte[] bytes = response(sent.size()).getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type","text/event-stream");
                exchange.sendResponseHeaders(200,bytes.length);
                exchange.getResponseBody().write(bytes);
            } catch (Exception ex) { throw new AssertionError(ex); }
        });
        server.start();
        try {
            var model = new AgentModel(json,"probe-only-key", URI.create("http://127.0.0.1:"+server.getAddress().getPort()+"/mock"));
            when(provider.configured()).thenReturn(true);
            doAnswer(inv -> { model.relay(inv.getArgument(0),inv.getArgument(1),inv.getArgument(2)); return null; })
                    .when(provider).relay(any(),any(),any());
            when(railway.execute(anyString(),any(),any(),any())).thenAnswer(inv -> {
                if (!"search_trains".equals(inv.getArgument(0))) return Map.of("status","OK","datasetVersion","fixture",
                        "results",List.of(Map.of("matches",List.of(Map.of("cityId","A"),Map.of("cityId","B"),Map.of("cityId","C")))));
                JsonNode args = inv.getArgument(1);
                assertEquals(2, args.at("/nodes/1/stayDays").intValue());
                assertFalse(args.has("dateQuote") || args.has("limit") || args.has("pricePreference") || args.has("compareSeat") || args.has("constraints"));
                return Map.of("status","MATCHED","datasetVersion","fixture", "candidates",List.of(
                        Map.of("id",id,"fares",List.of(Map.of("seatType","二等座","total","78.00","missingPrices",0)),
                                "plan",Map.of("status","MATCHED","legs",List.of(),"trains",List.of(
                                Map.of("trainCode","D1","from","厦门","to","福州","tickets",Map.of("queriedAt",java.time.OffsetDateTime.now().toString())))))));
            });
            var first = turn("帮我规划一下从厦门到杭州的旅行，中途经过福州，停留两天，尽量便宜。", null);
            assertEquals("出发日期",first.at("/task/pending").asText());
            verifyNoInteractions(railway);
            var second = turn("2026年12月28日，带老人，优先省钱",first.path("conversationId").asText());
            assertEquals("带老人",second.at("/task/constraints").asText());
            assertEquals("省钱",second.at("/task/pricePreference").asText());
            assertEquals(id, second.at("/candidates/0/id").textValue());
            assertEquals(4,second.path("batch").asInt());
            assertTrue(second.path("reply").asText().contains("无法比价"));
            assertEquals(4, sent.size());
            assertTrue(sent.get(1).contains("福州"));
            var last=json.readTree(sent.get(3));
            assertEquals("none",last.path("tool_choice").asText());
            assertTrue(last.at("/messages/0/content").asText().contains("uncommitted"));
            assertTrue(last.at("/messages/0/content").asText().contains("# 铁路旅行"));
            assertTrue(last.path("tools").toString().contains("dateQuote"));
            assertTrue(last.path("messages").toString().contains("R1-1"));
            assertFalse(last.toString().contains(id));
            for (int i=0;i<sent.size();i++) {
                var body=sent.get(i);
                assertFalse(body.contains("<cwd>") || body.contains("probe-only-key"));
                var offered=json.readTree(body).path("tools");
                var names=new HashSet<String>();
                offered.forEach(tool->names.add(tool.at("/function/name").asText()));
                assertEquals(i==0 ? Set.of("search_city","search_station") : AgentTurn.TOOLS,names);
                assertEquals(names.size(),offered.size());
            }
            var third=turn("刚才那项呢？",first.path("conversationId").asText());
            assertEquals(6,sent.size());
            var advice=json.readTree(sent.get(5));
            assertFalse(advice.has("tools"));
            assertEquals(2,advice.path("messages").size());
            assertFalse(advice.toString().contains("probe-only-key") || advice.toString().contains("R1-1") || advice.toString().contains(id));
            assertTrue(third.path("reply").asText().endsWith("行李多的话，先想好抵达后怎么去住处。"));
        } finally { server.stop(0); }
    }

    @Test void stalledStreamingBodyTimesOutAndReleasesInstalledPi() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        var finish = new java.util.concurrent.CountDownLatch(1);
        server.createContext("/stall", exchange -> {
            try (exchange) {
                exchange.getRequestBody().readAllBytes();
                exchange.getResponseHeaders().add("Content-Type","text/event-stream");
                exchange.sendResponseHeaders(200,0);
                exchange.getResponseBody().write(": ping\n\n".getBytes(StandardCharsets.UTF_8));
                exchange.getResponseBody().flush();
                finish.await(45,java.util.concurrent.TimeUnit.SECONDS);
            } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
        });
        server.start();
        try {
            var model = new AgentModel(json,"probe-only-key",URI.create("http://127.0.0.1:"+server.getAddress().getPort()+"/stall"));
            when(provider.configured()).thenReturn(true);
            doAnswer(inv -> { model.relay(inv.getArgument(0),inv.getArgument(1),inv.getArgument(2)); return null; })
                    .when(provider).relay(any(),any(),any());
            String origin = "http://127.0.0.1:"+port;
            var request = HttpRequest.newBuilder(URI.create(origin+"/api/agent/turns"))
                    .header("Origin",origin).header("Content-Type","application/json").timeout(Duration.ofSeconds(42))
                    .POST(HttpRequest.BodyPublishers.ofByteArray(json.writeValueAsBytes(Map.of("requestId",id,
                            "message","厦门到杭州", "routeVersion",0)))).build();
            var response = browser.send(request,HttpResponse.BodyHandlers.ofString());
            var frames = response.body().lines().toList();
            var last = json.readTree(frames.get(frames.size()-1));
            assertEquals("failed",last.path("type").asText(),response.body());
            assertEquals("model_timeout",last.at("/error/code").asText(),response.body());
            verifyNoInteractions(railway);
            assertFalse(response.body().contains("\"type\":\"result\""));
            // The relay aborts Pi on its own thread. EOF releases the browser before process reaping ends.
            long end = System.nanoTime() + Duration.ofSeconds(3).toNanos();
            while (true) {
                try (var a = com.railflow.common.ModelSlots.acquire(); var b = com.railflow.common.ModelSlots.acquire()) {
                    break;
                } catch (com.railflow.common.ApiException busy) {
                    if (System.nanoTime() >= end) throw busy;
                    Thread.sleep(20);
                }
            }
        } finally { finish.countDown(); server.stop(0); }
    }
}
