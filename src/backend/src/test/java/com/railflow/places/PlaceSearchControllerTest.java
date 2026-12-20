package com.railflow.places;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.railflow.common.GlobalExceptionHandler;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class PlaceSearchControllerTest {
    @Test
    void anonymousDetailRequiresOneExactId() throws Exception {
        String path = "/api/places/detail";
        mvc.perform(get(path).param("poiId", "A", "B")).andExpect(status().isUnprocessableEntity());
        mvc.perform(get(path).param("poiId", "A|B")).andExpect(status().isUnprocessableEntity());
        verifyNoInteractions(search);
        mvc.perform(get(path).param("poiId", "A")).andExpect(status().isNoContent());
        when(search.detail("B")).thenReturn(new AmapPlaceSearch.Attraction("B", "民宿", "苏州市",
                null, null, BigDecimal.ONE, BigDecimal.ONE, "住宿", null));
        mvc.perform(get(path).param("poiId", "B")).andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.poiId").value("B"));
    }


    @Test
    void incompleteCenterNeverFallsBackToCity() throws Exception {
        mvc.perform(get("/api/places/attractions").param("city", "南宁").param("centerKind", "STATION"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"));
        verifyNoInteractions(search);
    }

    @Test
    void passesPoiCenterAndDisablesCaching() throws Exception {
        var center = new AmapPlaceSearch.Center("POI", "公园", new BigDecimal("108"), new BigDecimal("22"), "A");
        when(search.attractions("南宁", null, null, 1, center))
                .thenReturn(new AmapPlaceSearch.Attractions("AMAP", "GCJ-02", "南宁", center, List.of()));
        mvc.perform(get("/api/places/attractions").param("city", "南宁").param("centerKind", "POI")
                        .param("centerName", "公园").param("longitude", "108").param("latitude", "22").param("poiId", "A"))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.center.poiId").value("A"))
                .andExpect(jsonPath("$.items").isEmpty());
    }

    private final AmapPlaceSearch search = mock(AmapPlaceSearch.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new PlaceSearchController(search))
            .setControllerAdvice(new GlobalExceptionHandler())
            .build();

    @ParameterizedTest
    @ValueSource(strings = {" ", "\u3000", "\u00a0", "\t\u3000\u202f"})
    void rejectsBlankQueriesBeforeInvokingPlaceSearch(String query) throws Exception {
        mvc.perform(get("/api/places").param("q", query))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"));

        verifyNoInteractions(search);
    }

    @Test
    void trimsUnicodeWhitespaceAtTheEdgesAndKeepsItInsideTheQuery() throws Exception {
        String keyword = "北京\u3000故宫";
        when(search.search(keyword)).thenReturn(new AmapPlaceSearch.Results("AMAP", "GCJ-02", List.of()));

        mvc.perform(get("/api/places").param("q", "\u3000 " + keyword + "\u00a0\t"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.source").value("AMAP"));
    }
}
