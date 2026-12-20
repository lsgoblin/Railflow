package com.railflow.places;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.railflow.common.ApiException;
import com.railflow.common.ErrorCode;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class AmapPlaceSearchTest {

    private static final String EMPTY = "{\"status\":\"1\",\"pois\":[]}";
    private static final String FIXTURE_KEY = "test-only-key";
    private final AtomicInteger calls = new AtomicInteger();
    private final AtomicReference<String> rawQuery = new AtomicReference<>();
    private final AtomicReference<String> path = new AtomicReference<>();
    private HttpServer server;

    private static final String CITY = """
            {"status":"1","pois":[
              {"id":"A","name":"人民公园","cityname":"南宁市","location":"108,22","type":"公园"},
              {"id":"A","name":"重复","cityname":"南宁市","location":"108,22"},
              {"id":"B","name":"人民公园","cityname":"南宁市","adname":"兴宁区","address":[],"location":"108,22.01"},
              {"id":"C","name":"人民公园","cityname":"桂林市","location":"108,22.02"},
              {"id":"D","name":"未核实","location":"108,22.03"},
              {"name":"缺ID","cityname":"南宁市","location":"108,22.04"},
              {"id":"E","name":"远处","cityname":"南宁市","location":"108,23"}
            ]}
            """;

    @Test
    void citySearchKeepsDistinctNamesakesAndOptionalFields() throws Exception {
        var search = start(FIXTURE_KEY, 200, CITY, Duration.ZERO, Duration.ZERO);
        var result = search.attractions("南宁", null, null, 2, null);
        assertNull(result.center());
        assertEquals(3, result.items().size());
        assertEquals("公园", result.items().get(0).category());
        assertNull(result.items().get(1).category());
        assertEquals("兴宁区", result.items().get(1).district());
        assertNull(result.items().get(1).address());
        assertNull(result.items().get(1).distanceMeters());
        assertTrue(rawQuery.get().contains("city=%E5%8D%97%E5%AE%81&citylimit=true&types=110000"));
        assertTrue(rawQuery.get().contains("&page=2"));
        search.attractions("南宁市", "人民公园", null, 1, null);
        assertFalse(rawQuery.get().contains("types="));
        assertTrue(rawQuery.get().contains("keywords="));
    }

    @Test
    void nearbyUsesRoundedCenterAndComputesDistanceWithoutProviderDistance() throws Exception {
        var search = start(FIXTURE_KEY, 200, CITY, Duration.ZERO, Duration.ZERO);
        var station = new AmapPlaceSearch.Center("STATION", "南宁站", new BigDecimal("108.0000004"),
                new BigDecimal("22"), null);
        var result = search.attractions("南宁", null, "110101", 1, station);
        assertEquals("/around", path.get());
        assertTrue(rawQuery.get().contains("types=110101&location=108.000000,22.000000&radius=5000"));
        assertEquals(station, result.center());
        assertEquals(2, result.items().size());
        assertEquals(0, result.items().get(0).distanceMeters());
        var poi = new AmapPlaceSearch.Center("POI", "人民公园", station.longitude(), station.latitude(), "A");
        var nearby = search.attractions("南宁", null, null, 1, poi);
        assertEquals(1, nearby.items().size());
        assertEquals("B", nearby.items().get(0).poiId());
        assertEquals(1112, nearby.items().get(0).distanceMeters());
    }

    @Test
    void invalidScopeNeverConsumesQuotaAndEmptyResultsStayEmpty() throws Exception {
        var search = start(FIXTURE_KEY, 200, EMPTY, Duration.ZERO, Duration.ofMinutes(1));
        assertThrows(ApiException.class, () -> search.attractions(" ", "公园", null, 1, null));
        assertThrows(ApiException.class, () -> search.attractions("南宁", null, "bad", 1, null));
        assertThrows(ApiException.class, () -> new AmapPlaceSearch.Center("POI","地点", BigDecimal.ONE, BigDecimal.ONE, null));
        assertThrows(ApiException.class, () -> new AmapPlaceSearch.Center("STATION","站", BigDecimal.ONE, BigDecimal.TEN.pow(2), null));
        assertEquals(0, calls.get());
        assertTrue(search.attractions("南宁", null, null, 1, null).items().isEmpty());
        assertEquals(ErrorCode.PLACE_SEARCH_RATE_LIMITED, assertThrows(ApiException.class, () -> search.search("站")).code());
    }

    @Test
    void unverifiedCityIsNotReportedAsAnEmptySearch() throws Exception {
        var search = start(FIXTURE_KEY, 200, """
                {"status":"1","pois":[{"id":"A","name":"公园","location":"108,22","cityname":[]}]}
                """, Duration.ZERO, Duration.ZERO);
        assertEquals(ErrorCode.PLACE_SEARCH_UNAVAILABLE, assertThrows(ApiException.class,
                () -> search.attractions("南宁", null, null, 1, null)).code());
    }

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void sendsEncodedKeywordsAndReturnsOnlyValidDistinctPlaces() throws Exception {
        AmapPlaceSearch search = start(FIXTURE_KEY, 200, """
                {"status":"1","pois":[
                  {"id":"B1","name":"博物馆","cityname":"北京市","adname":"东城区","address":"景山前街4号",
                   "location":"116.397,39.917","tel":"discard-me"},
                  {"id":"B1","name":"重复地点","location":"116.397,39.917"},
                  {"id":"B2","name":"另一个博物馆","pname":"北京市","cityname":[],"address":[],
                   "location":"116.38,39.91"},
                  {"id":"B3","name":"坏坐标","location":"116.3,999"}
                ]}
                """, Duration.ZERO, Duration.ZERO);
        AmapPlaceSearch.Results results = search.search("博物馆 + A&B");

        assertEquals("AMAP", results.source());
        assertEquals("GCJ-02", results.coordinateSystem());
        assertEquals(2, results.items().size());
        assertEquals(new AmapPlaceSearch.Place("B1", "博物馆", "北京市", "东城区", "景山前街4号",
                new BigDecimal("116.397"), new BigDecimal("39.917")), results.items().get(0));
        assertNull(results.items().get(1).city());
        assertNull(results.items().get(1).address());
        assertTrue(rawQuery.get().contains("keywords=%E5%8D%9A%E7%89%A9%E9%A6%86+%2B+A%26B"));
        assertTrue(rawQuery.get().contains("offset=10&page=1"));
        assertFalse(new ObjectMapper().writeValueAsString(results).contains("discard-me"));
    }

    @Test
    void validEmptyListIsSuccessful() throws Exception {
        assertTrue(start(FIXTURE_KEY, 200, EMPTY, Duration.ZERO, Duration.ZERO).search("不存在").items().isEmpty());
    }

    @ParameterizedTest
    @CsvSource({
            "10009, PLACE_SEARCH_PERMISSION_DENIED",
            "10012, PLACE_SEARCH_PERMISSION_DENIED",
            "10003, PLACE_SEARCH_QUOTA_EXCEEDED",
            "10044, PLACE_SEARCH_QUOTA_EXCEEDED",
            "10016, PLACE_SEARCH_UNAVAILABLE"
    })
    void mapsProviderErrorsWithoutEchoingTheProviderMessage(String infoCode, ErrorCode expected) throws Exception {
        String body = "{\"status\":\"0\",\"infocode\":\"" + infoCode + "\",\"info\":\"" + FIXTURE_KEY + "\"}";
        var search = start(FIXTURE_KEY, 200, body, Duration.ZERO, Duration.ZERO);
        ApiException error = assertThrows(ApiException.class, () -> search.search("博物馆"));
        assertEquals(expected, error.code());
        assertEquals(expected.defaultMessage(), error.getMessage());
    }

    @ParameterizedTest
    @CsvSource({"403, PLACE_SEARCH_PERMISSION_DENIED", "429, PLACE_SEARCH_QUOTA_EXCEEDED",
            "504, PLACE_SEARCH_TIMEOUT", "502, PLACE_SEARCH_UNAVAILABLE"})
    void mapsHttpFailures(int status, ErrorCode expected) throws Exception {
        var search = start(FIXTURE_KEY, status, "temporary failure", Duration.ZERO, Duration.ZERO);
        assertEquals(expected, assertThrows(ApiException.class, () -> search.search("博物馆")).code());
    }

    @Test
    void rejectsMalformedSuccessPayloads() throws Exception {
        var search = start(FIXTURE_KEY, 200, "{\"status\":\"1\",\"pois\":[{}]}", Duration.ZERO, Duration.ZERO);
        assertEquals(ErrorCode.PLACE_SEARCH_UNAVAILABLE,
                assertThrows(ApiException.class, () -> search.search("博物馆")).code());
    }

    @Test
    void timeoutAlsoAppliesWhenTheBodyStallsAfterHeaders() throws Exception {
        var search = start(FIXTURE_KEY, 200, EMPTY, Duration.ofSeconds(2), Duration.ZERO);
        assertEquals(ErrorCode.PLACE_SEARCH_TIMEOUT,
                assertThrows(ApiException.class, () -> search.search("博物馆")).code());
        assertEquals(1, calls.get());
    }

    @Test
    void missingKeyPreventsAnOutboundRequest() throws Exception {
        var search = start(" ", 200, EMPTY, Duration.ZERO, Duration.ZERO);
        assertEquals(ErrorCode.PLACE_SEARCH_NOT_CONFIGURED,
                assertThrows(ApiException.class, () -> search.search("博物馆")).code());
        assertEquals(0, calls.get());
    }

    @Test
    void requestsInsideTheLocalIntervalDoNotConsumeProviderQuota() throws Exception {
        var search = start(FIXTURE_KEY, 200, EMPTY, Duration.ZERO, Duration.ofMinutes(1));
        search.search("博物馆");
        assertEquals(ErrorCode.PLACE_SEARCH_RATE_LIMITED,
                assertThrows(ApiException.class, () -> search.search("博物馆")).code());
        assertEquals(1, calls.get());
    }

    @Test
    void pageUsesUnfilteredCountAndReliableParentIds() throws Exception {
        var service = start(FIXTURE_KEY, 200, """
                {"status":"1","count":"14","pois":[
                  {"id":"main","name":"甲山","cityname":"南京市","location":"118,32"},
                  {"id":"gate","name":"甲山东门","cityname":"南京市","parent":"main","location":"118,32"},
                  {"id":"main","name":"甲山","cityname":"南京市","location":"118,32"},
                  {"id":"other","name":"甲山","cityname":"南宁市","location":"108,22"},
                  {"id":"ctrl","name":"甲\\n山","cityname":"南京市","location":"118,32"},
                  {"id":"bad","name":"无坐标","cityname":"南京市"}]}
                """, Duration.ZERO, Duration.ZERO);
        var count = new AtomicInteger();
        var page = service.page("南京", null, null, 1, null, java.time.Instant.now().plusSeconds(3), count::incrementAndGet);
        assertEquals(2, page.result().items().size());
        assertEquals("main", page.parents().get("gate"));
        assertTrue(page.incomplete());
        assertTrue(page.hasMore());
        assertEquals(1, count.get());
        assertFalse(rawQuery.get().contains("location="));
    }

    @Test
    void sharedThrottleRefusesCallsBeyondTheRemainingBudget() throws Exception {
        var service = start(FIXTURE_KEY, 200, EMPTY, Duration.ZERO, Duration.ofSeconds(30));
        var count = new AtomicInteger();
        var deadline = java.time.Instant.now().plusSeconds(5);
        assertFalse(service.page("南京", null, null, 1, null, deadline, count::incrementAndGet).hasMore());
        assertEquals(ErrorCode.PLACE_SEARCH_TIMEOUT, assertThrows(ApiException.class, () ->
                service.page("南京", null, null, 2, null, deadline, count::incrementAndGet)).code());
        assertEquals(1, count.get());
        assertEquals(1, calls.get());
    }

    @Test
    void providerBodyCannotOutliveTheRemainingRecommendationBudget() throws Exception {
        var service = start(FIXTURE_KEY, 200, EMPTY, Duration.ofSeconds(2), Duration.ZERO);
        var count = new AtomicInteger();
        var deadline = java.time.Instant.now().plusMillis(350);
        assertEquals(ErrorCode.PLACE_SEARCH_TIMEOUT, assertThrows(ApiException.class, () ->
                service.page("南京", null, null, 1, null, deadline, count::incrementAndGet)).code());
        assertTrue(java.time.Instant.now().isBefore(deadline.plusMillis(500)));
        assertEquals(1, count.get());
        assertEquals(1, calls.get());
    }

    @Test
    void exactDetailUsesSingleEscapedIdAndNeverFallsBackToSearch() throws Exception {
        var search = start(FIXTURE_KEY, 200, """
                {"status":"1","count":"1","pois":[{"id":"A&B","name":"公园","type":"景点",
                "cityname":"南京市","adname":"测试区","location":"118.5,32"}]}
                """, Duration.ZERO, Duration.ZERO);
        var result = search.detail("A&B");
        assertEquals("/detail", path.get());
        assertTrue(rawQuery.get().endsWith("&id=A%26B"));
        assertEquals("南京市", result.city());
        assertEquals("景点", result.category());
        assertNull(result.distanceMeters());
        assertThrows(ApiException.class, () -> search.detail("a&b"));
        assertEquals(2, calls.get());
    }

    @Test
    void explicitEmptyDetailMeansMissing() throws Exception {
        var search = start(FIXTURE_KEY, 200, """
                {"status":"1","count":"0","pois":[]}
                """, Duration.ZERO, Duration.ZERO);
        assertNull(search.detail("A"));
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {
        "{\"status\":\"1\",\"pois\":[]}",
        "{\"status\":\"1\",\"count\":false,\"pois\":[]}",
        "{\"status\":\"1\",\"count\":0.5,\"pois\":[]}",
        "{\"status\":\"0\",\"infocode\":\"10003\"}",
        "{\"status\":\"1\",\"pois\":[{\"id\":\"A\",\"name\":\"x\",\"location\":\"1,2\"}]}",
        "{\"status\":\"1\",\"pois\":[{\"id\":\"A\"},{\"id\":\"A\"}]}"
    })
    void invalidDetailIsRetryable(String body) throws Exception {
        var search = start(FIXTURE_KEY, 200, body, Duration.ZERO, Duration.ZERO);
        assertThrows(ApiException.class, () -> search.detail("A"));
    }

    private AmapPlaceSearch start(String key, int status, String body, Duration bodyDelay, Duration interval) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            try (exchange) {
                calls.incrementAndGet();
                path.set(exchange.getRequestURI().getPath());
                rawQuery.set(exchange.getRequestURI().getRawQuery());
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(status, bytes.length);
                if (!bodyDelay.isZero()) {
                    Thread.sleep(bodyDelay.toMillis());
                }
                exchange.getResponseBody().write(bytes);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        });
        server.start();
        URI endpoint = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/fixture");
        Duration timeout = bodyDelay.isZero() ? Duration.ofSeconds(5) : Duration.ofSeconds(1);
        return new AmapPlaceSearch(key, new ObjectMapper(), endpoint, timeout, interval);
    }
}
