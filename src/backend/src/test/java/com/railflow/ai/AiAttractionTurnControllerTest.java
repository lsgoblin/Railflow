package com.railflow.ai;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.railflow.ai.AiAttractionTurnController.Candidates;
import com.railflow.ai.AiAttractionTurnController.Input;
import com.railflow.common.ApiException;
import com.railflow.common.ErrorCode;
import com.railflow.places.AmapPlaceSearch;
import com.railflow.places.AmapPlaceSearch.Attraction;
import com.railflow.places.AmapPlaceSearch.Attractions;
import com.railflow.places.AmapPlaceSearch.Center;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

class AiAttractionTurnControllerTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private final AmapPlaceSearch places = mock(AmapPlaceSearch.class);
    private final AiIntentService model = mock(AiIntentService.class);
    private final AiAttractionTurnController turns = new AiAttractionTurnController(
            new AttractionRecommendations(places, model));

    private void page(String keyword, int page, Center center, boolean more, Attraction... items) {
        when(places.page(eq("南宁"), eq(keyword), isNull(), eq(page), eq(center), any(), any()))
                .thenAnswer(call -> {
                    call.<Runnable>getArgument(6).run();
                    return new AmapPlaceSearch.Page(new Attractions("AMAP", "GCJ-02", "南宁", center,
                            List.of(items)), Map.of(), more, false);
                });
    }
    private final Attraction a = point("a", "甲公园", "公园");
    private final Attraction b = point("b", "乙山", null);
    private final Attraction c = point("c", "丙街", "商业街");
    private final Candidates current = new Candidates(1, 2, 3L, "南宁", null, null, List.of(), 1,
            List.of(), List.of(a, b, c), "AMAP", "GCJ-02", null, null, null, false, null);

    private Attraction point(String id, String name, String category) {
        return new Attraction(id, name, "南宁市", null, null, BigDecimal.valueOf(108),
                BigDecimal.valueOf(22), category, null);
    }

    private Input input(String message, Map<String, ?> command, Candidates list) {
        return new Input("abc", 1, 2L, 3L, "南宁", message, mapper.valueToTree(command), null, list, List.of(a));
    }

    @Test
    void cityFallbackAndPagingRetainFiltersAndSkipSeen() throws Exception {
        page("山水", 1, null, true, a, c);
        page("山水", 2, null, true, a, b, c);
        var first = turns.execute(input("下车附近想拍山水，不看商业街",
                Map.of("action", "NEARBY", "station", true, "keyword", "山水", "exclude", List.of("商业街")), null));
        assertTrue(first.reply().contains("全城"));
        assertEquals(List.of(a), first.list().items());
        assertTrue(first.tips().get(0).contains("建议"));
        var request = input("换一批", Map.of("action", "NEXT"), first.list());
        var next = turns.execute(mapper.readValue(mapper.writeValueAsBytes(request), Input.class));
        assertEquals(List.of(b), next.list().items());
        assertTrue(next.tips().get(0).contains("缺少"));
        page("山水", 3, null, false, a, b, c);
        assertTrue(turns.execute(input("换一批", Map.of("action", "NEXT"), next.list())).reply().contains("没有更多"));
    }

    @Test
    void secondNearbyUsesPoiCenterAndNextKeepsIt() {
        Center center = new Center("POI", b.name(), b.longitude(), b.latitude(), b.poiId());
        page(null, 1, center, true, a);
        page(null, 2, center, false, a);
        var result = turns.execute(input("第二个附近呢", Map.of("action", "NEARBY", "indices", List.of(2)), current));
        assertTrue(result.reply().contains("乙山"));
        assertTrue(result.reply().contains("直线距离"));
        var more = turns.execute(input("换一批", Map.of("action", "NEXT"), result.list()));
        assertEquals(center, more.list().center());
        verify(places).page(eq("南宁"), isNull(), isNull(), eq(2), eq(center), any(), any());
    }

    @Test
    void staleAndUnclearReferencesNeverDispatch() {
        var cmd = Map.of("action", "NEARBY", "indices", List.of(2));
        for (var change : Map.of("targetTrip", 2, "itineraryVersion", 3, "nodeId", 4, "city", "桂林").entrySet()) {
            var tree = mapper.valueToTree(current);
            ((com.fasterxml.jackson.databind.node.ObjectNode) tree).set(change.getKey(), mapper.valueToTree(change.getValue()));
            var stale = mapper.convertValue(tree, Candidates.class);
            assertEquals("ASK", turns.execute(input("第二个附近呢", cmd, stale)).action());
        }
        assertEquals("ASK", turns.execute(input("它附近", Map.of("action", "NEARBY"), current)).action());
        assertEquals("ASK", turns.execute(input("第二个附近呢", cmd, null)).action());
        verifyNoInteractions(places);
    }

    @Test
    void onlyExplicitEditsReturnAuthorizedIdsAndSummaryHasNoSideEffects() {
        var cmd = Map.of("action", "ADD", "indices", List.of(1, 2, 3, 3));
        var add = turns.execute(input("把第一和第三个加入南宁", cmd, current));
        assertEquals(List.of("a", "c"), add.poiIds());
        assertTrue(add.reply().contains("第2项"));
        for (String message : List.of("看看第一和第三个", "别加入第一和第三个", "加入第一和第三个吗")) {
            assertEquals("ASK", turns.execute(input(message, cmd, current)).action());
        }
        var remove = turns.execute(input("移除甲公园", Map.of("action", "REMOVE", "names", List.of("甲公园")), null));
        assertEquals(List.of("a"), remove.poiIds());
        assertEquals("SUMMARY", turns.execute(input("看看我的旅行计划", Map.of("action", "SUMMARY"), null)).action());
        var detail = turns.execute(input("第二个适合拍照吗", Map.of("action", "DETAIL", "indices", List.of(2)), current));
        assertTrue(detail.reply().contains("缺少类别"));
        verifyNoInteractions(places);
    }

    @Test
    void arrivalStationIsBoundToCurrentListAndTemporaryCityIsReadOnly() throws Exception {
        var station = new Center("STATION", "南宁东", a.longitude(), a.latitude(), null);
        page(null, 1, station, true, a);
        var search = new Input("abc", 1, 2L, 3L, "南宁", "下车附近",
                mapper.readTree("{\"action\":\"NEARBY\",\"station\":true}"), station, null, List.of());
        var response = turns.turn(search, new MockHttpServletRequest());
        assertEquals("no-store", response.getHeaders().getCacheControl());
        var result = mapper.readTree(mapper.writeValueAsBytes(response.getBody()));
        assertEquals("南宁东", result.at("/list/center/name").asText());
        assertEquals(1, result.get("dispatchedCalls").asInt());
        var next = input("换一批", Map.of("action", "NEXT"), response.getBody().list());
        assertEquals("ASK", turns.execute(next).action());
        var temporary = mapper.readValue("""
                {"requestId":"abc","targetTrip":1,"itineraryVersion":2,"nodeId":null,"city":"南宁",
                 "message":"加入第一个","attraction":{"action":"ADD","indices":[1]},"selected":[]}
                """, Input.class);
        assertEquals("ASK", turns.execute(temporary).action());
        verify(places).page(eq("南宁"), isNull(), isNull(), eq(1), eq(station), any(), any());
        verifyNoMoreInteractions(places);
    }

    @Test
    void resolvesUnknownNameByCityBeforeNearbyAndAsksForDuplicates() {
        var duplicate = point("d", b.name(), null);
        page(b.name(), 1, null, false, b, duplicate);
        var cmd = Map.of("action", "NEARBY", "names", List.of(b.name()));
        var first = turns.execute(input("乙山附近", cmd, null));
        assertNull(first.list().center());
        assertTrue(first.reply().contains("核对地址"));
        assertEquals("ASK", turns.execute(input("乙山附近", cmd, first.list())).action());
        assertEquals("ASK", turns.execute(input("加入乙山",
                Map.of("action", "ADD", "names", List.of(b.name())), first.list())).action());
        verify(places).page(eq("南宁"), eq(b.name()), isNull(), eq(1), isNull(), any(), any());
        verifyNoMoreInteractions(places);
    }

    @Test
    void stationDoesNotRestrictCityAndProbesNeverManufacturePois() throws Exception {
        var arrival = new Center("STATION", "南宁东", BigDecimal.valueOf(109), BigDecimal.valueOf(23), null);
        var in = new Input("r", 1, 2L, 3L, "南宁", "找景点", mapper.readTree("""
                {"action":"SEARCH","city":"南宁","all":false,"keyword":null,"exclude":[],
                 "indices":[],"names":[],"station":false}
                """), arrival, null, List.of());
        var gate = point("gate", "甲公园东侧", "出入口");
        var unrelated = point("other", "甲公园旧址", "古迹");
        when(model.attractionNames(eq("南宁"), any(), any(), any())).thenAnswer(call -> {
            call.<Runnable>getArgument(3).run();
            return List.of("乙山", "不存在的地点");
        });
        var start = java.time.Instant.now();
        when(places.page(eq("南宁"), isNull(), isNull(), eq(1), isNull(), any(), any())).thenAnswer(call -> {
            java.time.Instant limit = call.getArgument(5);
            assertFalse(limit.isAfter(java.time.Instant.now().plusSeconds(15)));
            assertTrue(limit.isAfter(start.plusSeconds(14)));
            call.<Runnable>getArgument(6).run();
            return new AmapPlaceSearch.Page(new Attractions("AMAP", "GCJ-02", "南宁", null,
                    List.of(a, gate, unrelated, a)), Map.of("gate", "a"), false, false);
        });
        page("乙山", 1, null, false, b);
        page("不存在的地点", 1, null, false, c);
        var result = turns.execute(in);
        assertEquals("POPULAR", result.list().mode());
        assertNull(result.list().center());
        assertEquals(List.of(b, a, unrelated), result.list().items());
        assertEquals(3, result.dispatchedCalls());
        assertEquals(1, result.modelCalls());
        assertEquals(3, result.tips().size());
        assertTrue(result.tips().get(0).contains("缺少"));
        assertTrue(result.tips().get(1).contains("公园"));
        assertFalse(mapper.writeValueAsString(result).contains("不存在的地点"));
        assertFalse(result.list().hasMore());
        verifyNoMoreInteractionsAfterExhaustion(result.list());
    }

    private void verifyNoMoreInteractionsAfterExhaustion(Candidates list) {
        clearInvocations(places, model);
        var end = turns.execute(input("换一批", Map.of("action", "NEXT"), list));
        assertEquals(List.of(), end.list().items());
        assertEquals(List.of(), end.tips());
        assertFalse(end.list().hasMore());
        assertEquals(0, end.dispatchedCalls());
        verifyNoInteractions(places, model);
    }

    @Test
    void conditionsAccumulateAndExplicitCorrectionsReplaceOnlyTheirFields() throws Exception {
        var history = point("h", "城墙", "古迹");
        page("历史文化", 1, null, true, a, c, history);
        var first = turns.execute(input("喜欢历史，不要商业街", Map.of("action", "SEARCH",
                "interests", List.of("历史文化"), "exclude", List.of("商业街")), null));
        assertEquals("PERSONALIZED", first.list().mode());
        assertEquals(List.of(history, a), first.list().items());
        var follow = input("只有三小时，得回南宁站", Map.of("action", "SEARCH",
                "preferences", Map.of("timeLimitMinutes", 180, "returnStation", "南宁站")), first.list());
        var second = turns.execute(mapper.readValue(mapper.writeValueAsBytes(follow), Input.class));
        assertEquals(first.list().items(), second.list().items());
        assertEquals(180, second.list().preferences().timeLimitMinutes());
        assertEquals("南宁站", second.list().preferences().returnStation());
        assertTrue(second.reply().contains("无法保证"));
        page("自然风光", 1, null, true, history, a, c);
        var changed = turns.execute(input("改成自然风光，取消时限", Map.of("action", "SEARCH",
                "interests", List.of("自然风光"), "replace", List.of("interests", "timeLimitMinutes")), second.list()));
        var prefs = changed.list().preferences();
        assertEquals(List.of("自然风光"), prefs.interests());
        assertNull(prefs.timeLimitMinutes());
        assertEquals("南宁站", prefs.returnStation());
        assertEquals(List.of("商业街"), prefs.exclude());
        assertEquals(List.of(a, history), changed.list().items());
        var center = new Center("POI", a.name(), a.longitude(), a.latitude(), a.poiId());
        page("自然风光", 1, center, true, b, c);
        page("自然风光", 2, center, false, b, c);
        var nearby = turns.execute(input("第一个附近", Map.of("action", "NEARBY", "indices", List.of(1)), changed.list()));
        assertEquals("NEARBY", nearby.list().mode());
        assertEquals(prefs, nearby.list().preferences());
        assertEquals(List.of(b), nearby.list().items());
        var end = turns.execute(input("下一批", Map.of("action", "NEXT"), nearby.list()));
        assertEquals(center, end.list().center());
        assertEquals(prefs, end.list().preferences());
        assertEquals(2, end.list().page());
        assertFalse(end.list().hasMore());
        assertTrue(end.list().items().isEmpty());
        assertEquals(List.of("b"), end.list().seen());
    }

    @Test
    void oldListAndExcludedEmptyPageDoNotLoseTheCursor() {
        page(null, 2, null, true, a, b, c);
        page(null, 3, null, false, point("d", "新公园", "公园"));
        var empty = turns.execute(input("换一批", Map.of("action", "NEXT"), current));
        assertTrue(empty.list().items().isEmpty());
        assertTrue(empty.list().hasMore());
        assertEquals(List.of("a", "b", "c"), empty.list().seen());
        var last = turns.execute(input("换一批", Map.of("action", "NEXT"), empty.list()));
        assertEquals("d", last.list().items().get(0).poiId());
        assertFalse(last.list().hasMore());
        verifyNoInteractions(model);
    }

    @Test
    void modelTimeoutDegradesOnlyOnceAndRetainsExclusions() {
        when(model.attractionNames(any(), any(), any(), any())).thenAnswer(call -> {
            call.<Runnable>getArgument(3).run();
            throw new ApiException(ErrorCode.AI_TIMEOUT);
        });
        page(null, 1, null, true, c);
        var first = turns.execute(input("历史，不要商业街", Map.of("action", "SEARCH",
                "interests", List.of("历史"), "exclude", List.of("商业街")), null));
        assertTrue(first.list().degraded());
        assertTrue(first.reply().contains("普通地点"));
        assertTrue(first.list().items().isEmpty());
        assertTrue(first.list().hasMore());
        assertEquals(1, first.dispatchedCalls());
        assertEquals(1, first.modelCalls());
        page(null, 2, null, false, a, c);
        var next = turns.execute(input("下一批", Map.of("action", "NEXT"), first.list()));
        assertEquals(List.of(a), next.list().items());
        assertEquals(0, next.modelCalls());
        assertFalse(next.list().hasMore());
        verify(model).attractionNames(any(), any(), any(), any());
    }

    @Test
    void namedConflictAsksBeforeDispatchAndExplicitRemovalAllowsSearch() {
        page(null, 1, null, true, b);
        var old = turns.execute(input("不看公园", Map.of("action", "SEARCH", "exclude", List.of("公园")), null)).list();
        var conflict = turns.execute(input("甲公园", Map.of("action", "SEARCH", "names", List.of(a.name())), old));
        assertEquals("ASK", conflict.action());
        assertTrue(conflict.reply().contains("是否取消"));
        assertEquals(0, conflict.dispatchedCalls());
        assertNull(conflict.list());
        page(a.name(), 1, null, false, a);
        var confirmed = turns.execute(input("取消排除公园，查找甲公园", Map.of("action", "SEARCH",
                "names", List.of(a.name()), "replace", List.of("exclude")), old));
        assertEquals(List.of(a), confirmed.list().items());
        assertEquals(List.of("公园"), old.exclude());
    }

    @Test
    void canonicalNatureInterestMatchesParkWhileKeepingSearchKeyword() {
        page("山水", 1, null, false, a);
        var result = turns.execute(input("想拍山水", Map.of("action", "SEARCH", "keyword", "山水",
                "interests", List.of("自然风光")), null));
        assertTrue(result.tips().get(0).contains("兴趣相符"));
    }

    @Test
    void multilineSearchRetriesFailedPrimaryWithoutRepeatingProbe() {
        when(model.attractionNames(any(), any(), any(), any())).thenReturn(List.of("乙山"));
        page("乙山", 1, null, false, b);
        when(places.page(eq("南宁"), isNull(), isNull(), eq(1), isNull(), any(), any()))
                .thenThrow(new ApiException(ErrorCode.PLACE_SEARCH_TIMEOUT))
                .thenReturn(new AmapPlaceSearch.Page(new Attractions("AMAP", "GCJ-02", "南宁", null,
                        List.of(a, b)), Map.of(), false, false));
        var first = turns.execute(input("推荐\r\n\t景点", Map.of("action", "SEARCH"), null)).list();
        assertEquals(List.of(b), first.items());
        assertTrue(first.hasMore());
        assertEquals(0, first.page());
        var retry = turns.execute(input("换一批", Map.of("action", "NEXT"), first)).list();
        assertEquals(1, retry.page());
        assertEquals(List.of(a), retry.items());
    }

    @Test
    void partialProviderTimeoutDoesNotTurnIntoExhaustion() {
        when(model.attractionNames(any(), any(), any(), any())).thenReturn(List.of("乙山"));
        page(null, 1, null, false, a);
        when(places.page(anyString(), eq("乙山"), isNull(), eq(1), isNull(), any(), any())).thenAnswer(call -> {
            call.<Runnable>getArgument(6).run();
            throw new ApiException(ErrorCode.PLACE_SEARCH_TIMEOUT);
        });
        var result = turns.execute(input("推荐", Map.of("action", "SEARCH"), null));
        assertEquals(List.of(a), result.list().items());
        assertTrue(result.list().hasMore());
        assertTrue(result.list().degraded());
        assertTrue(result.reply().contains("不完整"));
        assertEquals(2, result.dispatchedCalls());
    }

    @Test
    void unclearConditionsAndMalformedCommandsDoNotDispatch() {
        var ask = turns.execute(input("那样的", Map.of("action", "SEARCH", "clarify", true), current));
        assertEquals("ASK", ask.action());
        assertEquals(0, ask.dispatchedCalls());
        for (var bad : List.of(Map.of("timeLimitMinutes", 0), Map.of("returnStation", " "),
                Map.of("interests", List.of(3)), Map.of("replace", List.of("city")))) {
            var command = new java.util.HashMap<String, Object>(bad);
            command.put("action", "SEARCH");
            assertEquals(ErrorCode.VALIDATION_FAILED,
                    assertThrows(ApiException.class, () -> turns.execute(input("测试", command, null))).code());
        }
        verifyNoInteractions(places, model);
    }

    @Test
    void routeJsonRoundTripAndRemoteRejectionPreserveTheEnvelope() throws Exception {
        var mvc = org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(turns)
                .setControllerAdvice(new com.railflow.common.GlobalExceptionHandler()).build();
        String path = "/api/ai/attraction-turn";
        String body = """
                {"requestId":"r","targetTrip":1,"itineraryVersion":2,"nodeId":3,"city":"南宁",
                 "message":"推荐全城景点","attraction":{"action":"SEARCH","city":"南宁","all":false,
                 "keyword":null,"exclude":[],"indices":[],"names":[],"station":false},
                 "station":{"kind":"STATION","name":"南宁站","longitude":109,"latitude":23,"poiId":null},
                 "current":null,"selected":[]}
                """;
        mvc.perform(post(path).contentType("application/json").content(body).with(request -> {
            request.setRemoteAddr("192.0.2.12");
            return request;
        })).andExpect(status().isForbidden()).andExpect(jsonPath("$.error.code").value("AI_LOCAL_ONLY"));
        verifyNoInteractions(places, model);
        page(null, 1, null, true, a);
        page(null, 2, null, false, a, b);
        var response = mvc.perform(post(path).contentType("application/json").content(body))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.list.mode").value("POPULAR"))
                .andExpect(jsonPath("$.list.seen[0]").value("a"))
                .andExpect(jsonPath("$.list.preferences.interests").isEmpty())
                .andExpect(jsonPath("$.tips.length()").value(1)).andReturn().getResponse();
        var next = (com.fasterxml.jackson.databind.node.ObjectNode) mapper.readTree(body);
        next.set("current", mapper.readTree(response.getContentAsByteArray()).path("list"));
        next.putObject("attraction").put("action", "NEXT");
        mvc.perform(post(path).contentType("application/json").content(mapper.writeValueAsBytes(next)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.list.page").value(2))
                .andExpect(jsonPath("$.list.items[0].poiId").value("b"))
                .andExpect(jsonPath("$.list.hasMore").value(false));
        doThrow(new ApiException(ErrorCode.PLACE_SEARCH_NOT_CONFIGURED)).when(places)
                .page(anyString(), isNull(), isNull(), eq(1), isNull(), any(), any());
        mvc.perform(post(path).contentType("application/json").content(body))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error.code").value("PLACE_SEARCH_NOT_CONFIGURED"))
                .andExpect(jsonPath("$.list").doesNotExist());
    }

    @Test
    void explicitEntranceBeatsFuzzyResultsAndSameNameNeedsConfirmation() {
        var gate = point("g", "甲公园东门", "出入口");
        page(gate.name(), 1, null, false, a, gate, c);
        var direct = turns.execute(input("找甲公园东门", Map.of("action", "SEARCH",
                "names", List.of(gate.name())), null));
        assertEquals(List.of(gate), direct.list().items());
        verifyNoInteractions(model);
        var other = new Attraction("o", a.name(), "南宁", "青秀区", "乙路", a.longitude(), a.latitude(), null, null);
        page(a.name(), 1, null, false, a, other);
        var namesakes = turns.execute(input("找甲公园", Map.of("action", "SEARCH",
                "names", List.of(a.name())), null));
        assertTrue(namesakes.reply().contains("核对地址"));
        assertTrue(namesakes.tips().get(1).contains("青秀区乙路"));
        assertEquals("ASK", turns.execute(input("加入甲公园", Map.of("action", "ADD",
                "names", List.of(a.name())), namesakes.list())).action());
    }

    @Test
    void mismatchedIdentifiersAndConditionsAreRejectedBeforeDispatch() throws Exception {
        var tree = (com.fasterxml.jackson.databind.node.ObjectNode) mapper.valueToTree(current);
        var first = (com.fasterxml.jackson.databind.node.ObjectNode) tree.at("/items/0");
        first.put("city", "桂林").put("district", "南宁");
        assertThrows(ApiException.class, () -> turns.execute(input("换一批", Map.of("action", "NEXT"),
                mapper.treeToValue(tree, Candidates.class))));
        first.put("city", "南宁").put("poiId", "b");
        assertThrows(ApiException.class, () -> turns.execute(input("换一批", Map.of("action", "NEXT"),
                mapper.treeToValue(tree, Candidates.class))));
        first.put("poiId", "a");
        tree.set("preferences", mapper.readTree("{\"interests\":[],\"exclude\":[\"商业街\"]}"));
        assertThrows(ApiException.class, () -> turns.execute(input("换一批", Map.of("action", "NEXT"),
                mapper.treeToValue(tree, Candidates.class))));
        verifyNoInteractions(places, model);
    }

    @Test
    void endpointIsLocalAndPropagatesPlaceFailure() {
        var request = new MockHttpServletRequest();
        var in = input("推荐景点", Map.of("action", "SEARCH"), null);
        request.setRemoteAddr("192.0.2.1");
        assertEquals(ErrorCode.AI_LOCAL_ONLY, assertThrows(ApiException.class, () -> turns.turn(in, request)).code());
        verifyNoInteractions(places);
        request.setRemoteAddr("127.0.0.1");
        when(places.page(eq("南宁"), isNull(), isNull(), eq(1), isNull(), any(), any()))
                .thenThrow(new ApiException(ErrorCode.PLACE_SEARCH_TIMEOUT));
        assertEquals(ErrorCode.PLACE_SEARCH_TIMEOUT, assertThrows(ApiException.class, () -> turns.turn(in, request)).code());
    }
}
