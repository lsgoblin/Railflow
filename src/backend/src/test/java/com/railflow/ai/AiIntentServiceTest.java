package com.railflow.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.railflow.common.ApiException;
import com.railflow.common.ErrorCode;
import com.railflow.common.ModelSlots;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;

class AiIntentServiceTest {
    private static final Clock BEIJING = Clock.fixed(Instant.parse("2026-11-25T16:01:00Z"), ZoneOffset.ofHours(8));
    private final ObjectMapper mapper = new ObjectMapper();
    private HttpServer server;

    @AfterEach
    void stopServer() {
        if (server != null) server.stop(0);
    }

    @Test
    void legacyRequestsShareBothPiSlotsWithoutLeakingTheirOwnPermit() throws Exception {
        var received = new AtomicReference<JsonNode>();
        var model = fixture(503, "", Duration.ofSeconds(2), received);
        try (var first = ModelSlots.acquire(); var second = ModelSlots.acquire()) {
            assertEquals(ErrorCode.AI_BUSY, assertThrows(ApiException.class, () ->
                    model.parse("从北京出发", mapper.createObjectNode())).code());
            assertNull(received.get());
        }
        assertEquals(ErrorCode.AI_UNAVAILABLE, assertThrows(ApiException.class, () ->
                model.parse("从北京出发", mapper.createObjectNode())).code());
    }

    @Test
    void headerOnlyProviderCannotHoldSharedSlotsForever() throws Exception {
        var stalled = new java.util.concurrent.CountDownLatch(1);
        var entered = new java.util.concurrent.CountDownLatch(1);
        server = HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/chat/completions", exchange -> {
            try (exchange) {
                exchange.getRequestBody().readAllBytes();
                exchange.sendResponseHeaders(200,0);
                exchange.getResponseBody().write(123);
                exchange.getResponseBody().flush();
                entered.countDown();
                stalled.await(5, java.util.concurrent.TimeUnit.SECONDS);
            } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
        });
        server.start();
        try (var first = ModelSlots.acquire()) {
            var model = service(Duration.ofMillis(500));
            assertEquals(ErrorCode.AI_TIMEOUT, assertThrows(ApiException.class, () ->
                    model.parse("从北京出发", mapper.createObjectNode())).code());
            assertEquals(0, entered.getCount());
            long until = System.nanoTime() + Duration.ofSeconds(2).toNanos();
            while (true) {
                try (var recovered = ModelSlots.acquire()) { break; }
                catch (ApiException ex) {
                    if (System.nanoTime() >= until) throw ex;
                    Thread.sleep(10);
                }
            }
        } finally { stalled.countDown(); }
    }

    @Test
    void preservesTravelScopeAndSuggestionSource() throws Exception {
        var service = fixture(200, """
                {"operation":"QUERY","boundary":"QUERY_ONLY","origin":"广州","destination":"哈尔滨",
                 "travel":{"totalDays":7,"explore":true,"lastPreference":"尽量不坐高铁"},
                 "preference":"不赶路","stops":[{"place":"武汉","action":"STOP","suggested":true,"stayDays":2}]}
                """, Duration.ofSeconds(3), new AtomicReference<>());
        var result = service.parse("广州到哈尔滨七天沿途看看", mapper.createObjectNode());
        assertEquals(7, result.travel().totalDays());
        assertEquals("尽量不坐高铁", result.travel().lastPreference());
        assertEquals(true, result.stops().get(0).suggested());
        assertNull(result.minimumTransferMinutes());
        assertNull(result.departureDate());
    }

    @Test
    void sendsJsonFormatAndResolvesRelativeDateAtBeijingMidnight() throws Exception {
        var request = new AtomicReference<JsonNode>();
        var service = fixture(200, """
                {"origin":"北京南站","destination":"哈尔滨","departureOffsetDays":0,
                 "preference":"慢节奏铁路出行","stops":[{"place":"沈阳","action":"STOP","stayDays":2}]}
                """, Duration.ofSeconds(3), request);
        var result = service.parse("今天北京南出发去哈尔滨，在沈阳停两天，慢慢坐火车", mapper.createObjectNode());
        assertEquals(LocalDate.of(2026, 11, 26), result.departureDate());
        assertNull(result.referenceDate());
        assertNull(result.minimumTransferMinutes());
        assertEquals("北京南站", result.origin());
        assertEquals("哈尔滨", result.destination());
        assertEquals("慢节奏铁路出行", result.preference());
        assertEquals(List.of(new AiIntentService.Stop("沈阳", "STOP", 2, null, null, false)), result.stops());
        assertEquals("json_object", request.get().path("response_format").path("type").textValue());
    }

    @ParameterizedTest
    @ValueSource(strings = {"   ", "{\"origin\":", "{\"departureOffsetDays\":\"0\"}",
            "{\"stops\":[{\"place\":\"沈阳\",\"action\":\"PASS\",\"stayDays\":1}]}",
            "{\"departureDate\":\"2026-02-30\"}", "{\"origin\":\"北京\"} {}",
            "{\"origin\":\"北京\",\"origin\":\"上海\"}", "{\"destination\":\"北京\",\"region\":\"新疆\"}",
            "{\"stops\":[{\"place\":\"天津\",\"action\":\"STOP\",\"position\":\"FIRST\",\"relativeTo\":\"济南\"}]}",
            "{\"stops\":[{\"place\":\"天津\",\"action\":\"STOP\",\"relativeTo\":\"济南\"}]}",
            "{\"stops\":[{\"place\":\"天津\",\"action\":\"REMOVE\",\"position\":\"BEFORE\"}]}"})
    void rejectsBlankTruncatedOrInvalidContent(String content) throws Exception {
        var service = new AiIntentService("", null, "fixture", mapper, BEIJING, Duration.ofSeconds(1));
        assertEquals(ErrorCode.AI_INVALID_RESPONSE, assertThrows(ApiException.class,
                () -> service.decode(response("stop", content), LocalDate.now(BEIJING))).code());
    }

    @Test
    void preservesRelativePositionAndAllowsMissingAnchorForClarification() throws IOException {
        var service = new AiIntentService("", null, "fixture", mapper, BEIJING, Duration.ofSeconds(1));
        byte[] body = response("stop", """
                {"stops":[{"place":"天津","action":"STOP","stayDays":1,"position":"BEFORE","relativeTo":"济南"},
                          {"place":"郑州","action":"UNCLEAR","position":"AFTER"}]}
                """);
        assertEquals(List.of(new AiIntentService.Stop("天津", "STOP", 1, "BEFORE", "济南", false),
                new AiIntentService.Stop("郑州", "UNCLEAR", null, "AFTER", null, false)),
                service.decode(body, LocalDate.now(BEIJING)).stops());
    }

    @ParameterizedTest
    @CsvSource({"CREATE, ITINERARY_CHANGE", "MODIFY, ITINERARY_CHANGE", "QUERY, QUERY_ONLY", "COMPARE, QUERY_ONLY",
            "EXPLAIN,", "ATTRACTIONS,", "GREETING,", "OUT_OF_SCOPE,"})
    void decodesOperationAndBoundary(String operation, String boundary) throws IOException {
        var service = new AiIntentService("", null, "fixture", mapper, BEIJING, Duration.ofSeconds(1));
        var fields = mapper.createObjectNode().put("operation", operation).put("boundary", boundary);
        var intent = service.decode(response("stop", fields.toString()), LocalDate.now(BEIJING));
        assertEquals(operation, intent.operation().name());
        assertEquals(boundary, intent.boundary() == null ? null : intent.boundary().name());
    }

    @Test
    void decodesTargetLocalWindowAndStrictlyValidatesTimeAndScopeFields() throws IOException {
        var service = new AiIntentService("", null, "fixture", mapper, BEIJING, Duration.ofSeconds(1));
        String valid = """
                {"operation":"QUERY","boundary":"QUERY_ONLY","minimumTransferMinutes":40,
                 "railPreferences":{"targetTrip":2,"earliest":"10:00","latest":"10:00"}}
                """;
        var intent = service.decode(response("stop", valid), LocalDate.now(BEIJING));
        assertEquals(2, intent.railPreferences().targetTrip());
        assertEquals(40, intent.minimumTransferMinutes());
        assertEquals("10:00", intent.railPreferences().earliest());
        for (String invalid : List.of(valid.replace("10:00", "24:00"),
                valid.replace("\"targetTrip\":2", "\"targetTrip\":2.5"),
                valid.replace("\"targetTrip\":2", "\"sessionTransfer\":\"true\""))) {
            assertEquals(ErrorCode.AI_INVALID_RESPONSE, assertThrows(ApiException.class,
                    () -> service.decode(response("stop", invalid), LocalDate.now(BEIJING))).code());
        }
    }

    @Test
    void keepsFirstQuerySeparateFromAuthorizedAlternatives() throws IOException {
        var service = new AiIntentService("", null, "fixture", mapper, BEIJING, Duration.ofSeconds(1));
        var intent = service.decode(response("stop", """
                {"operation":"QUERY","boundary":"QUERY_ONLY","continueWhen":"NO_MATCH",
                 "origin":"VNP","destination":"NKH","departureOffsetDays":0,"referenceDate":"2026-11-16",
                 "alternatives":[{"departureOffsetDays":1,"origin":"BJP"},{"destination":"南京站"}]}
                """), LocalDate.now(BEIJING));
        assertEquals("VNP", intent.origin());
        assertEquals("NKH", intent.destination());
        assertEquals(LocalDate.of(2026, 11, 26), intent.departureDate());
        assertEquals(LocalDate.of(2026, 11, 16), intent.referenceDate());
        assertEquals(AiIntentService.ContinueWhen.NO_MATCH, intent.continueWhen());
        assertEquals(List.of(new AiIntentService.Alternative(LocalDate.of(2026, 11, 27), "BJP", null),
                new AiIntentService.Alternative(null, null, "南京站")), intent.alternatives());
        assertEquals(List.of(), service.decode(response("stop", """
                {"operation":"QUERY","boundary":"QUERY_ONLY","alternatives":[]}
                """), LocalDate.now(BEIJING)).alternatives());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"operation\":\"UNKNOWN\"}",
            "{\"operation\":\"QUERY\",\"boundary\":\"ITINERARY_CHANGE\"}",
            "{\"operation\":\"MODIFY\",\"boundary\":\"QUERY_ONLY\"}",
            "{\"operation\":\"GREETING\",\"origin\":\"VNP\"}",
            "{\"operation\":\"ATTRACTIONS\",\"alternatives\":[]}",
            "{\"boundary\":\"QUERY_ONLY\"}",
            "{\"operation\":\"QUERY\",\"boundary\":\"QUERY_ONLY\",\"continueWhen\":\"TIMEOUT\"}",
            "{\"operation\":\"QUERY\",\"boundary\":\"QUERY_ONLY\",\"alternatives\":[{}]}",
            "{\"operation\":\"QUERY\",\"boundary\":\"QUERY_ONLY\",\"alternatives\":[{\"anyStation\":true}]}",
            "{\"operation\":\"QUERY\",\"boundary\":\"QUERY_ONLY\",\"alternatives\":[{\"departureDate\":\"2026-11-27\",\"departureOffsetDays\":1}]}"})
    void rejectsInvalidRoutingAndUnboundedAlternatives(String content) throws IOException {
        var service = new AiIntentService("", null, "fixture", mapper, BEIJING, Duration.ofSeconds(1));
        assertEquals(ErrorCode.AI_INVALID_RESPONSE, assertThrows(ApiException.class,
                () -> service.decode(response("stop", content), LocalDate.now(BEIJING))).code());
    }

    @Test
    void legacyEndpointCallAcceptsLegacyResponseButRoutingCallerRequiresOperation() throws IOException {
        var controller = new AiController(fixture(200, """
                {"origin":"VNP","destination":"NKH","departureOffsetDays":0,"stops":[]}
                """, Duration.ofSeconds(3), new AtomicReference<>()));
        var connection = new MockHttpServletRequest();
        var intent = controller.intent(mapper.readTree("""
                {"message":"从北京南到南京南","context":{}}
                """), connection).getBody();
        assertEquals("VNP", intent.origin());
        assertEquals(LocalDate.of(2026, 11, 26), intent.departureDate());
        assertNull(intent.operation());
        assertNull(intent.alternatives());
        var routed = mapper.readTree("""
                {"message":"只查询","context":{"intentRouting":true}}
                """);
        assertEquals(ErrorCode.AI_INVALID_RESPONSE, assertThrows(ApiException.class,
                () -> controller.intent(routed, connection)).code());
    }

    @Test
    void rejectsValidJsonWhenTheProviderReportsTruncation() throws Exception {
        var service = new AiIntentService("", null, "fixture", mapper, BEIJING, Duration.ofSeconds(1));
        assertEquals(ErrorCode.AI_INVALID_RESPONSE, assertThrows(ApiException.class,
                () -> service.decode(response("length", "{\"destination\":\"北京\"}"), LocalDate.now(BEIJING))).code());
    }

    @ParameterizedTest
    @CsvSource({"429, AI_BUSY", "504, AI_TIMEOUT", "502, AI_UNAVAILABLE"})
    void mapsProviderErrors(int status, ErrorCode expected) throws Exception {
        var service = fixture(status, "", Duration.ofSeconds(3), new AtomicReference<>());
        assertEquals(expected, assertThrows(ApiException.class,
                () -> service.parse("从北京出发", mapper.createObjectNode())).code());
    }

    @Test
    void timesOutWithNoProviderResponseBody() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/chat/completions", exchange -> {
            try (exchange) {
                exchange.sendResponseHeaders(200, 200);
                exchange.getResponseBody().write('{');
                exchange.getResponseBody().flush();
                Thread.sleep(450);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        });
        server.start();
        var service = service(Duration.ofMillis(150));
        assertEquals(ErrorCode.AI_TIMEOUT, assertThrows(ApiException.class,
                () -> service.parse("从北京出发", mapper.createObjectNode())).code());
    }

    @Test
    void rejectsRemoteAndUnicodeBlankRequestsBeforeCallingProvider() throws IOException {
        var controller = new AiController(null);
        var connection = new MockHttpServletRequest();
        JsonNode blank = mapper.readTree("""
                {"message":"　","context":{}}
                """);
        assertEquals(ErrorCode.VALIDATION_FAILED, assertThrows(ApiException.class,
                () -> controller.intent(blank, connection)).code());
        connection.setRemoteAddr("192.0.2.1");
        assertEquals(ErrorCode.AI_LOCAL_ONLY, assertThrows(ApiException.class,
                () -> controller.intent(blank, connection)).code());
    }

    @Test
    void preservesPendingQuestionAcrossSocialIntent() throws Exception {
        var request = new AtomicReference<JsonNode>();
        var service = fixture(200, """
                {"operation":"GREETING","reply":"  你好呀，去南宁这趟从哪出发？  "}
                """, Duration.ofSeconds(3), request);
        var context = mapper.createObjectNode().put("naturalDialogue", true)
                .put("pendingQuestion", "从哪个城市出发？").put("boundary", "QUERY_ONLY");
        var intent = service.parse("你好", context);
        assertEquals("你好呀，去南宁这趟从哪出发？", intent.reply());
        assertNull(intent.boundary());
        var input = mapper.readTree(request.get().path("messages").get(1).path("content").asText());
        assertEquals(context, input.path("context"));
        assertEquals(false, request.get().path("messages").get(0).path("content").asText().contains("resumeTrip"));
    }

    @Test
    void enablesTripSelectionOnlyForAnUnresolvedTarget() throws Exception {
        var request = new AtomicReference<JsonNode>();
        var service = fixture(200, """
                {"operation":"MODIFY","boundary":"ITINERARY_CHANGE","resumeTrip":true,"railPreferences":{"targetTrip":2}}
                """, Duration.ofSeconds(3), request);
        var context = mapper.createObjectNode().put("pendingTripRequest", "其中一趟改到明天")
                .put("operation", "MODIFY").put("boundary", "ITINERARY_CHANGE");
        var intent = service.parse("第二趟", context);
        assertEquals(true, intent.resumeTrip());
        assertEquals(2, intent.railPreferences().targetTrip());
        assertEquals(true, request.get().path("messages").get(0).path("content").asText().contains("resumeTrip"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"operation\":\"GREETING\"}", "{\"operation\":\"OUT_OF_SCOPE\",\"reply\":\" \"}",
            "{\"operation\":\"GREETING\",\"reply\":\"你好\",\"origin\":\"广州\"}",
            "{\"operation\":\"GREETING\",\"reply\":42}", "{\"operation\":\"ATTRACTIONS\",\"reply\":\"a\\nb\"}",
            "{\"operation\":\"GREETING\",\"reply\":\"a\\u2028b\"}", "{\"operation\":\"GREETING\",\"reply\":\"a\\u2029b\"}",
            "{\"operation\":\"QUERY\",\"boundary\":\"QUERY_ONLY\",\"resumeTrip\":true,\"railPreferences\":{\"targetTrip\":2}}"})
    void rejectsInvalidSocialReplies(String content) throws Exception {
        var service = fixture(200, content, Duration.ofSeconds(3), new AtomicReference<>());
        assertEquals(ErrorCode.AI_INVALID_RESPONSE, assertThrows(ApiException.class,
                () -> service.parse("你好", mapper.createObjectNode().put("naturalDialogue", true))).code());
    }

    @Test
    void questionOnlyReturnsTextWithNoStore() throws Exception {
        var request = new AtomicReference<JsonNode>();
        var service = fixture(200, "{\"reply\":\"去南宁这趟，你从哪儿出发？\"}", Duration.ofSeconds(3), request);
        var input = mapper.createObjectNode().put("question", "从哪个城市出发？").put("destination", "南宁");
        var result = new AiController(service).question(input, new MockHttpServletRequest());
        assertEquals(Map.of("reply", "去南宁这趟，你从哪儿出发？"), result.getBody());
        assertEquals("no-store", result.getHeaders().getCacheControl());
        assertEquals(input, mapper.readTree(request.get().path("messages").get(1).path("content").asText()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"reply\":null}", "{\"reply\":\"a\\nb\"}",
            "{\"reply\":\"从哪走？\",\"operation\":\"MODIFY\"}", "{\"reply\":\"a\",\"reply\":\"b\"}"})
    void rejectsMalformedQuestionsAndExtraActions(String content) throws Exception {
        var service = fixture(200, content, Duration.ofSeconds(3), new AtomicReference<>());
        assertEquals(ErrorCode.AI_INVALID_RESPONSE, assertThrows(ApiException.class,
                () -> service.question(mapper.createObjectNode().put("question", "从哪里出发？"))).code());
    }

    @Test
    void questionsAreLocalAndBounded() {
        var controller = new AiController(null);
        var connection = new MockHttpServletRequest();
        var data = mapper.createObjectNode().put("question", "　");
        assertEquals(ErrorCode.VALIDATION_FAILED, assertThrows(ApiException.class,
                () -> controller.question(data, connection)).code());
        data.put("question", "\u00a0\u202f");
        assertEquals(ErrorCode.VALIDATION_FAILED, assertThrows(ApiException.class,
                () -> controller.question(data, connection)).code());
        data.put("question", "a".repeat(6000));
        assertEquals(ErrorCode.VALIDATION_FAILED, assertThrows(ApiException.class,
                () -> controller.question(data, connection)).code());
        connection.setRemoteAddr("192.0.2.1");
        assertEquals(ErrorCode.AI_LOCAL_ONLY, assertThrows(ApiException.class,
                () -> controller.question(data, connection)).code());
    }

    @Test
    void pendingDateAllowsOnlyExactReadOnlyReferenceAndPreservesDraft() throws Exception {
        var ctx = mapper.readTree("""
                {"intentRouting":true,"naturalDialogue":true,"pendingQuestion":"哪天出发？",
                 "origin":"广州","destination":"桂林","stops":[{"place":"南宁","stayDays":2}],
                 "operation":"CREATE","boundary":"ITINERARY_CHANGE","targetTrip":1,
                 "attraction":{"city":"南宁","names":["甲公园","乙山"]}}
                """);
        JsonNode original = ctx.deepCopy();
        var request = new AtomicReference<JsonNode>();
        var model = fixture(200, """
                {"operation":"CREATE","boundary":"ITINERARY_CHANGE","departureOffsetDays":1}
                """, Duration.ofSeconds(3), request);
        for (String query : List.of("第二个附近呢？", "第2项周边", "第二个景点附近呢?")) {
            var result = model.parse(query, ctx);
            assertEquals(AiIntentService.Operation.ATTRACTIONS, result.operation());
            assertEquals(AiIntentService.AttractionAction.NEARBY, result.attraction().action());
            assertEquals(List.of(2), result.attraction().indices());
            assertNull(result.boundary());
            assertNull(result.railPreferences());
            assertNull(result.departureDate());
        }
        assertNull(request.get());
        assertEquals(original, ctx);
        var answer = model.parse("明天出发", ctx);
        assertEquals(LocalDate.of(2026, 11, 27), answer.departureDate());
        assertEquals(original, mapper.readTree(request.get().at("/messages/1/content").asText()).get("context"));
    }

    @Test
    void ambiguousOrMixedReferencesStillRequireStrictModelDecoding() throws Exception {
        var ctx = mapper.readTree("""
                {"pendingQuestion":"哪天出发？","attraction":{"city":"南宁","names":["甲","乙"]}}
                """);
        var model = fixture(200, """
                {"operation":"ATTRACTIONS","operation":null,"attraction":{"action":"NEARBY","indices":[2]}}
                """, Duration.ofSeconds(3), new AtomicReference<>());
        for (String query : List.of("第三个附近呢？", "第二个附近呢？加入第一项", "明天出发，第二个附近呢？")) {
            assertEquals(ErrorCode.AI_INVALID_RESPONSE, assertThrows(ApiException.class, () -> model.parse(query, ctx)).code());
        }
        assertThrows(ApiException.class, () -> model.parse("第二个附近呢？", mapper.createObjectNode()));
    }

    @Test
    void keepsMixedGoalsAndRoutesFollowUpWithoutRailConditions() throws Exception {
        var service = service(Duration.ofSeconds(3));
        var today = LocalDate.of(2026, 12, 16);
        var mixed = service.decode(response("stop", """
                {"operation":"CREATE","boundary":"ITINERARY_CHANGE","origin":"广州","destination":"桂林",
                 "stops":[{"place":"南宁","action":"STOP"}],"attraction":{"action":"SEARCH","city":"南宁"}}
                """), today);
        assertEquals("桂林", mixed.destination());
        assertEquals("南宁", mixed.stops().get(0).place());
        assertNull(mixed.departureDate());
        assertEquals("南宁", mixed.attraction().city());
        var follow = service.decode(response("stop", """
                {"operation":"ATTRACTIONS","attraction":{"action":"NEARBY","indices":[2]}}
                """), today);
        assertNull(follow.boundary());
        assertEquals(List.of(2), follow.attraction().indices());
        var answer = service.decode(response("stop", """
                {"operation":"CREATE","boundary":"ITINERARY_CHANGE","departureOffsetDays":1}
                """), today);
        assertEquals(today.plusDays(1), answer.departureDate());
        assertNull(answer.attraction());
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"action\":\"ADD\",\"all\":true}", "{\"action\":\"REMOVE\",\"indices\":[0]}",
            "{\"action\":\"NEARBY\",\"longitude\":120}", "{\"action\":\"PLAN\"}"})
    void rejectsUncontrolledAttractionCommands(String command) throws Exception {
        var service = service(Duration.ofSeconds(3));
        byte[] body = response("stop", "{\"operation\":\"ATTRACTIONS\",\"attraction\":" + command + "}");
        assertEquals(ErrorCode.AI_INVALID_RESPONSE, assertThrows(ApiException.class,
                () -> service.decode(body, LocalDate.of(2026, 12, 16))).code());
    }

    @Test
    void extractsOnlyPreferenceChangesAlongsideTheExistingOperation() throws Exception {
        var service = service(Duration.ofSeconds(3));
        var parsed = service.decode(response("stop", """
                {"operation":"ATTRACTIONS","attraction":{"action":"SEARCH","interests":["历史文化"],
                 "exclude":["商业街"],"timeLimitMinutes":180,"returnStation":"南京站","replace":["interests"]}}
                """), LocalDate.now(BEIJING)).attraction();
        assertEquals(List.of("历史文化"), parsed.interests());
        assertEquals(List.of("商业街"), parsed.exclude());
        assertEquals(180, parsed.timeLimitMinutes());
        assertEquals("南京站", parsed.returnStation());
        assertEquals(List.of("interests"), parsed.replace());
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"names\":[\"甲\",\"乙\",\"丙\"]}", "{\"names\":[\"  \"]}",
            "{\"names\":[{\"poiId\":\"X\"}]}", "{\"names\":[],\"address\":\"模型编造\"}"})
    void suggestionsCannotSupplyFactsOrExceedProbeBudget(String content) throws Exception {
        var service = fixture(200, content, Duration.ofSeconds(3), new AtomicReference<>());
        var prefs = AttractionRecommendations.Preferences.previous(null);
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        assertEquals(ErrorCode.AI_INVALID_RESPONSE, assertThrows(ApiException.class, () ->
                service.attractionNames("南京", prefs, BEIJING.instant().plusSeconds(5), calls::incrementAndGet)).code());
        assertEquals(1, calls.get());
    }

    @Test
    void modelReceivesCityAndConditionsWithoutPrivateItineraryData() throws Exception {
        var sent = new AtomicReference<JsonNode>();
        var service = fixture(200, "{\"names\":[\"明城墙\",\"明城墙\"]}", Duration.ofSeconds(3), sent);
        var prefs = new AttractionRecommendations.Preferences(List.of("历史"), List.of("商业街"), 180, "南京站");
        assertEquals(List.of("明城墙"), service.attractionNames("南京", prefs,
                BEIJING.instant().plusSeconds(5), () -> {}));
        var payload = mapper.readTree(sent.get().at("/messages/1/content").textValue());
        assertEquals(2, payload.size());
        assertEquals("南京", payload.path("city").textValue());
        assertEquals(180, payload.at("/preferences/timeLimitMinutes").intValue());
    }

    private AiIntentService fixture(int status, String content, Duration timeout,
                                    AtomicReference<JsonNode> request) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        byte[] body = response("stop", content);
        server.createContext("/chat/completions", exchange -> {
            try (exchange) {
                request.set(mapper.readTree(exchange.getRequestBody()));
                exchange.sendResponseHeaders(status, body.length);
                exchange.getResponseBody().write(body);
            }
        });
        server.start();
        return service(timeout);
    }

    private AiIntentService service(Duration timeout) {
        return new AiIntentService("test-only-key", URI.create("http://127.0.0.1:" + (server == null ? 1 : server.getAddress().getPort())
                + "/chat/completions"), "fixture", mapper, BEIJING, timeout);
    }

    private byte[] response(String finish, String content) throws IOException {
        return mapper.writeValueAsBytes(Map.of("choices", List.of(Map.of("finish_reason", finish,
                "message", Map.of("content", content)))));
    }
}
