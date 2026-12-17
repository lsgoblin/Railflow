package com.railflow.ai;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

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
    private final AiAttractionTurnController turns = new AiAttractionTurnController(places);
    private final Attraction a = point("a", "甲公园", "公园");
    private final Attraction b = point("b", "乙山", null);
    private final Attraction c = point("c", "丙街", "商业街");
    private final Candidates current = new Candidates(1, 2, 3L, "南宁", null, null, List.of(), 1,
            List.of(), List.of(a, b, c), "AMAP", "GCJ-02", null);

    private Attraction point(String id, String name, String category) {
        return new Attraction(id, name, "南宁市", null, null, BigDecimal.valueOf(108),
                BigDecimal.valueOf(22), category, null);
    }

    private Input input(String message, Map<String, ?> command, Candidates list) {
        return new Input("abc", 1, 2L, 3L, "南宁", message, mapper.valueToTree(command), null, list, List.of(a));
    }

    @Test
    void cityFallbackAndPagingRetainFiltersAndSkipSeen() throws Exception {
        when(places.attractions("南宁", "山水", null, 1, null))
                .thenReturn(new Attractions("AMAP", "GCJ-02", "南宁", null, List.of(a, c)));
        when(places.attractions("南宁", "山水", null, 2, null))
                .thenReturn(new Attractions("AMAP", "GCJ-02", "南宁", null, List.of(a, b, c)));
        var first = turns.execute(input("下车附近想拍山水，不看商业街",
                Map.of("action", "NEARBY", "station", true, "keyword", "山水", "exclude", List.of("商业街")), null));
        assertTrue(first.reply().contains("全城"));
        assertEquals(List.of(a), first.list().items());
        assertTrue(first.tips().get(0).contains("建议"));
        var request = input("换一批", Map.of("action", "NEXT"), first.list());
        var next = turns.execute(mapper.readValue(mapper.writeValueAsBytes(request), Input.class));
        assertEquals(List.of(b), next.list().items());
        assertTrue(next.tips().get(0).contains("缺少"));
        when(places.attractions("南宁", "山水", null, 3, null))
                .thenReturn(new Attractions("AMAP", "GCJ-02", "南宁", null, List.of(a, b, c)));
        assertTrue(turns.execute(input("换一批", Map.of("action", "NEXT"), next.list())).reply().contains("没有更多"));
    }

    @Test
    void secondNearbyUsesPoiCenterAndNextKeepsIt() {
        Center center = new Center("POI", b.name(), b.longitude(), b.latitude(), b.poiId());
        when(places.attractions(eq("南宁"), isNull(), isNull(), anyInt(), eq(center)))
                .thenReturn(new Attractions("AMAP", "GCJ-02", "南宁", center, List.of(a)));
        var result = turns.execute(input("第二个附近呢", Map.of("action", "NEARBY", "indices", List.of(2)), current));
        assertTrue(result.reply().contains("乙山"));
        assertTrue(result.reply().contains("直线距离"));
        var more = turns.execute(input("换一批", Map.of("action", "NEXT"), result.list()));
        assertEquals(center, more.list().center());
        verify(places).attractions("南宁", null, null, 2, center);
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
        when(places.attractions("南宁", null, null, 1, station))
                .thenReturn(new Attractions("AMAP", "GCJ-02", "南宁", station, List.of(a)));
        var search = new Input("abc", 1, 2L, 3L, "南宁", "推荐景点",
                mapper.readTree("{\"action\":\"SEARCH\"}"), station, null, List.of());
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
        verify(places).attractions("南宁", null, null, 1, station);
        verifyNoMoreInteractions(places);
    }

    @Test
    void resolvesUnknownNameByCityBeforeNearbyAndAsksForDuplicates() {
        var duplicate = point("d", b.name(), null);
        when(places.attractions("南宁", b.name(), null, 1, null))
                .thenReturn(new Attractions("AMAP", "GCJ-02", "南宁", null, List.of(b, duplicate)));
        var cmd = Map.of("action", "NEARBY", "names", List.of(b.name()));
        var first = turns.execute(input("乙山附近", cmd, null));
        assertNull(first.list().center());
        assertTrue(first.reply().contains("核对地址"));
        assertEquals("ASK", turns.execute(input("乙山附近", cmd, first.list())).action());
        assertEquals("ASK", turns.execute(input("加入乙山",
                Map.of("action", "ADD", "names", List.of(b.name())), first.list())).action());
        verify(places).attractions("南宁", b.name(), null, 1, null);
        verifyNoMoreInteractions(places);
    }

    @Test
    void endpointIsLocalAndPropagatesPlaceFailure() {
        var request = new MockHttpServletRequest();
        var in = input("推荐景点", Map.of("action", "SEARCH"), null);
        request.setRemoteAddr("192.0.2.1");
        assertEquals(ErrorCode.AI_LOCAL_ONLY, assertThrows(ApiException.class, () -> turns.turn(in, request)).code());
        verifyNoInteractions(places);
        request.setRemoteAddr("127.0.0.1");
        when(places.attractions("南宁", null, null, 1, null)).thenThrow(new ApiException(ErrorCode.PLACE_SEARCH_TIMEOUT));
        assertEquals(ErrorCode.PLACE_SEARCH_TIMEOUT, assertThrows(ApiException.class, () -> turns.turn(in, request)).code());
    }
}
