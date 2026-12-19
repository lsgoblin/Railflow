package com.railflow.ai;

import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.railflow.ai.AiAttractionTurnController.Candidates;
import com.railflow.ai.AiAttractionTurnController.Input;
import com.railflow.ai.AiAttractionTurnController.Result;
import com.railflow.places.AmapPlaceSearch.Attraction;
import com.railflow.places.AmapPlaceSearch.Center;
import com.railflow.places.NanjingPlaces;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class NanjingRecommendationTest {
    private final ObjectMapper json = new ObjectMapper();
    private final List<JsonNode> prompts = new CopyOnWriteArrayList<>();
    private HttpServer server;

    @AfterEach
    void stopModel() {
        if (server != null) server.stop(0);
    }

    private AiIntentService localModel() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/chat/completions", exchange -> {
            try (exchange) {
                JsonNode input = json.readTree(exchange.getRequestBody());
                var payload = json.readTree(input.at("/messages/1/content").textValue());
                String content;
                if (payload.has("message")) {
                    content = switch (payload.path("message").asText()) {
                        case "喜欢历史文化，不要商业街" -> """
                                {"operation":"ATTRACTIONS","attraction":{"action":"SEARCH","interests":["历史文化"],"exclude":["商业街"]}}
                                """;
                        case "只有三小时，要回南京站" -> """
                                {"operation":"ATTRACTIONS","attraction":{"action":"SEARCH","timeLimitMinutes":180,"returnStation":"南京站"}}
                                """;
                        default -> "{}";
                    };
                } else {
                    prompts.add(payload);
                    content = "{\"names\":[\"南京博物院\",\"虚构景区\"]}";
                }
                byte[] response = json.writeValueAsBytes(Map.of("choices", List.of(Map.of(
                        "finish_reason", "stop", "message", Map.of("content", content)))));
                exchange.sendResponseHeaders(200, response.length);
                exchange.getResponseBody().write(response);
            }
        });
        server.start();
        var uri = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/chat/completions");
        return new AiIntentService("fixture", uri, "fixture", json, Clock.systemUTC(), Duration.ofSeconds(3));
    }

    private Input input(String message, Object command, Candidates current) throws IOException {
        var station = new Center("STATION", "南京站", new BigDecimal("118.8"), new BigDecimal("32.1"), null);
        var request = new Input("request", 1, 3L, 4L, "南京", message, json.valueToTree(command), station, current, List.of());
        return json.readValue(json.writeValueAsBytes(request), Input.class);
    }

    private static List<String> ids(Result result) {
        return result.list().items().stream().map(Attraction::poiId).toList();
    }

    @Test
    void cityRecommendationsUseVerifiedFactsAndCarryConditionsIntoNearbySearch() throws Exception {
        try (var places = new NanjingPlaces()) {
            var model = localModel();
            var turns = new AiAttractionTurnController(new AttractionRecommendations(places.client(), model));
            var first = turns.execute(input("推荐南京景点", Map.of("action", "SEARCH"), null));
            assertEquals("POPULAR", first.list().mode());
            assertNull(first.list().center());
            assertEquals("南京", prompts.get(0).path("city").textValue());
            assertEquals(1, first.modelCalls());
            assertEquals(3, first.dispatchedCalls());
            assertEquals(3, places.requests.size());
            assertTrue(places.requests.stream().allMatch(q -> q.startsWith("/place/text?")
                    && q.contains("city=南京&citylimit=true") && !q.contains("location=")));
            assertTrue(places.requests.get(1).contains("keywords=南京博物院&"));
            assertTrue(places.requests.get(2).contains("keywords=虚构景区&"));
            // The remote landmark beats the station-side park. Its two namesakes retain separate IDs.
            assertEquals(List.of("museum", "branch", "park", "street"), ids(first));
            assertEquals(0, BigDecimal.valueOf(32).compareTo(first.list().items().get(0).latitude()));
            assertTrue(first.reply().contains("核对地址"));
            assertEquals(ids(first).size(), first.tips().size());
            assertTrue(first.tips().get(0).contains("玄武区测试甲路1号"));
            assertTrue(first.tips().get(1).contains("秦淮区测试乙路2号"));
            assertTrue(first.tips().get(2).contains("公园") && first.tips().get(2).contains("测试丙路3号"));
            assertTrue(first.tips().get(3).contains("商业街"));
            assertFalse(json.writeValueAsString(first).contains("虚构景区"));
            var ambiguous = turns.execute(input("加入南京博物院", Map.of("action", "ADD",
                    "names", List.of("南京博物院")), first.list()));
            assertEquals("ASK", ambiguous.action());
            assertTrue(ambiguous.poiIds().isEmpty());
            assertEquals(3, places.requests.size());

            String history = "喜欢历史文化，不要商业街";
            var context = json.createObjectNode().put("naturalDialogue", true);
            var second = turns.execute(input(history, model.parse(history, context).attraction(), first.list()));
            assertEquals("PERSONALIZED", second.list().mode());
            assertEquals(List.of("museum", "branch", "park"), ids(second));
            assertTrue(second.tips().get(0).contains("兴趣相符"));
            assertFalse(second.tips().get(2).contains("兴趣相符"));
            assertTrue(places.requests.get(3).contains("keywords=历史文化&"));

            String back = "只有三小时，要回南京站";
            var third = turns.execute(input(back, model.parse(back, context).attraction(), second.list()));
            assertEquals(3, prompts.size());
            assertEquals("历史文化", prompts.get(2).at("/preferences/interests/0").textValue());
            assertEquals("商业街", prompts.get(2).at("/preferences/exclude/0").textValue());
            assertEquals(180, prompts.get(2).at("/preferences/timeLimitMinutes").intValue());
            assertEquals("南京站", prompts.get(2).at("/preferences/returnStation").textValue());
            assertEquals(9, places.requests.size());
            assertTrue(places.requests.get(6).contains("keywords=历史文化&"));
            assertEquals(ids(second), ids(third));
            assertNull(third.list().center());
            assertTrue(third.reply().contains("营业时间、交通和游览耗时未知"));
            assertTrue(third.reply().contains("无法保证游完或按时返站"));

            var nearby = turns.execute(input("第一个附近", Map.of("action", "NEARBY", "indices", List.of(1)), third.list()));
            assertEquals("NEARBY", nearby.list().mode());
            assertEquals("museum", nearby.list().center().poiId());
            assertEquals(third.list().preferences(), nearby.list().preferences());
            assertEquals(List.of("near"), ids(nearby));
            assertEquals(1112, nearby.list().items().get(0).distanceMeters());
            assertTrue(nearby.tips().get(0).contains("直线约1112米"));
            assertTrue(places.requests.get(9).startsWith("/place/around?"));
            assertTrue(places.requests.get(9).contains("radius=5000"));
            assertEquals(0, nearby.modelCalls());
        }
    }
}
