package com.railflow.favorites;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.railflow.auth.SessionAccess;
import com.railflow.common.GlobalExceptionHandler;
import com.railflow.rail.CityCatalog;
import com.railflow.rail.DatasetResolver;
import javax.sql.DataSource;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import com.railflow.places.AmapPlaceSearch;
import com.railflow.places.AmapPlaceSearch.Attraction;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class FavoriteControllerTest {
    private static final String API = "/api/me/attraction-favorites";
    private static final String ACCOUNT = "X-RailFlow-Account";
    private static final String CITY = "la-luang-prabang";
    private static final String JSON = "{\"cityId\":\"" + CITY + "\"}";
    private static final FavoriteMapper.Row ROW = new FavoriteMapper.Row("Test-A", CITY,
            LocalDateTime.parse("2026-12-18T01:02:03.123"));
    private final FavoriteMapper mapper = mock(FavoriteMapper.class);
    private final Favorites.Verifier verifier = mock(Favorites.Verifier.class);
    private final Favorites service = new Favorites(mapper, () -> Map.of(CITY, "测试城", "320100", "南京市"), verifier);
    private final MockMvc mvc = mvc(service);

    static MockMvc mvc(Favorites service) {
        return withController(new FavoriteController(service, new ObjectMapper()));
    }

    private static MockMvc withController(FavoriteController controller) {
        return MockMvcBuilders.standaloneSetup(controller)
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    static MockHttpSession session(long id) {
        var session = new MockHttpSession();
        session.setAttribute(SessionAccess.class.getName() + ".account", new SessionAccess.Account(id, "synthetic"));
        return session;
    }

    private static MockHttpServletRequestBuilder signed(MockHttpServletRequestBuilder request) {
        return request.session(session(1)).header(ACCOUNT, "1").header("Origin", "http://localhost");
    }

    private static MockHttpServletRequestBuilder save(String body) {
        return put(API + "/Test-A").contentType("application/json").content(body);
    }

    static Favorites.Verified verified(String id, String city) {
        return new Favorites.Verified(city, new Attraction(id, "合成测试点", "测试城", "", "",
                BigDecimal.valueOf(118.8), BigDecimal.valueOf(32.1), "测试", null));
    }

    @Test
    void noProviderNeverClaimsSuccess() throws Exception {
        MockMvc disabled;
        try (var context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().setActiveProfiles("web");
            context.registerBean(ObjectMapper.class, () -> new ObjectMapper());
            context.registerBean(AmapPlaceSearch.class, () -> mock(AmapPlaceSearch.class));
            context.registerBean(CityCatalog.class, () -> mock(CityCatalog.class));
            context.registerBean(DatasetResolver.class, () -> mock(DatasetResolver.class));
            context.registerBean(SqlSessionFactoryBean.class, () -> {
                var factory = new SqlSessionFactoryBean();
                factory.setDataSource(mock(DataSource.class));
                return factory;
            });
            context.scan("com.railflow.favorites");
            context.refresh();
            assertEquals(1, context.getBeansOfType(Favorites.class).size());
            assertEquals(1, context.getBeansOfType(FavoriteMapper.class).size());
            disabled = withController(context.getBean(FavoriteController.class));
        }
        for (var request : List.of(get(API), get(API + "/status").param("poiId", "A"),
                get(API + "/Test-A/detail"), save(JSON), delete(API + "/Test-A"))) {
            disabled.perform(signed(request)).andExpect(status().isServiceUnavailable())
                    .andExpect(header().string("Cache-Control", "no-store"))
                    .andExpect(jsonPath("$.error.code").value("FAVORITES_UNAVAILABLE"));
        }
    }

    @Test
    void nonWebProfileDoesNotRegisterFavorites() {
        try (var context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().setActiveProfiles("schema");
            context.scan("com.railflow.favorites");
            context.refresh();
            assertTrue(context.getBeansOfType(Favorites.class).isEmpty());
            assertTrue(context.getBeansOfType(FavoriteMapper.class).isEmpty());
            assertTrue(context.getBeansOfType(FavoriteController.class).isEmpty());
        }
    }

    @Test
    void registrationRequiresApprovalAndVerifierBeforeDataAccess() {
        var config = new FavoriteConfiguration();
        var provider = java.util.Optional.of(verifier);
        var datasets = mock(DatasetResolver.class);
        var cities = mock(CityCatalog.class);
        for (var blocked : List.of(config.favorites(mapper, datasets, cities, provider, false),
                config.favorites(mapper, datasets, cities, java.util.Optional.empty(), true))) {
            assertThrows(Favorites.Failure.class, () -> blocked.status(1, List.of("Test-A")));
        }
        verifyNoInteractions(mapper, datasets, cities, verifier);
        when(mapper.status(1, List.of("Test-A"))).thenReturn(List.of("Test-A"));
        var enabled = config.favorites(mapper, datasets, cities, provider, true);
        assertEquals(List.of("Test-A"), enabled.status(1, List.of("Test-A")).favoritePoiIds());
    }

    @Test
    void exactVerifierResolvesOnlyOneCatalogCityAndRejectsAmbiguity() throws Exception {
        var places = mock(AmapPlaceSearch.class);
        var city = new CityCatalog.CityDetail(
                new CityCatalog.City("x", "测试城市", "", null, null, "", "", 0, 0), List.of());
        var point = verified("Test-A", "x").place();
        when(places.detail("Test-A")).thenReturn(point);
        var exact = new AmapFavoriteVerifier(places, () -> Map.of("x", city));
        assertEquals("x", exact.lookup("Test-A").cityId());
        assertNull(exact.lookup("missing"));
        for (var catalog : List.of(Map.<String, CityCatalog.CityDetail>of(), Map.of("x", city, "y", city))) {
            var ambiguous = new AmapFavoriteVerifier(places, () -> catalog);
            assertThrows(Favorites.VerificationUnavailable.class, () -> ambiguous.lookup("Test-A"));
        }
    }

    @Test
    void rejectsAnonymousStaleTabAndCrossOriginBeforeAccess() throws Exception {
        mvc.perform(save("bad")).andExpect(status().isUnauthorized()).andExpect(header().string("Cache-Control", "no-store"));
        mvc.perform(get(API).session(session(2)).header(ACCOUNT, "1")).andExpect(status().isUnauthorized());
        mvc.perform(save(JSON).session(session(1)).header(ACCOUNT, "1")).andExpect(status().isForbidden());
        mvc.perform(delete(API + "/A").session(session(1)).header(ACCOUNT, "1").header("Origin", "https://other.invalid"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(mapper, verifier);
    }

    @Test
    void rejectsForgedFieldsInvalidBatchesAndCursors() throws Exception {
        for (String body : List.of("", "{", "{}", "null", "{\"cityId\":1}", JSON + JSON,
                "{\"cityId\":\"x\",\"cityId\":\"y\"}", "{\"cityId\":\"x\",\"userId\":1}",
                "{\"cityId\":\"320100\",\"name\":\"fake\"}")) {
            mvc.perform(signed(save(body))).andExpect(status().isBadRequest());
        }
        for (var request : List.of(get(API).param("owner", "2"), get(API).param("limit", "0"),
                get(API).param("limit", "21"), get(API).param("cityId", "x", "y"),
                get(API).param("cursor", "bad"), get(API + "/status"),
                get(API + "/status").param("poiId", "a".repeat(65)),
                get(API + "/status").param("poiId", java.util.Collections.nCopies(21, "A").toArray(String[]::new)))) {
            mvc.perform(signed(request)).andExpect(status().isBadRequest());
        }
        verifyNoInteractions(mapper, verifier);
    }

    @Test
    void listAndStatusNeverFetchDetails() throws Exception {
        when(mapper.counts(1)).thenReturn(List.of(new FavoriteMapper.Count(CITY, 1), new FavoriteMapper.Count("old", 2)));
        when(mapper.page(1, CITY, null, null, 11)).thenReturn(List.of(ROW));
        mvc.perform(signed(get(API).param("cityId", CITY))).andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(3)).andExpect(jsonPath("$.filteredTotal").value(1))
                .andExpect(jsonPath("$.cities[0].count").value(1)).andExpect(jsonPath("$.items[0].availability").value("RETRY"))
                .andExpect(jsonPath("$.items[0].place").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.items[0].createdAt").value("2026-12-18T01:02:03.123Z"));
        when(mapper.status(1, List.of("A", "a"))).thenReturn(List.of("a"));
        mvc.perform(signed(get(API + "/status").param("poiId", "A", "a", "A")))
                .andExpect(jsonPath("$.favoritePoiIds[0]").value("a"));
        verifyNoInteractions(verifier);
    }

    @Test
    void verifiesExactIdentityAndNeverAcceptsSubstitutes() throws Exception {
        when(verifier.lookup("Test-A")).thenReturn(null, verified("Other", CITY), verified("Test-A", "320100"))
                .thenThrow(new Favorites.VerificationUnavailable());
        mvc.perform(signed(save(JSON))).andExpect(status().isNotFound());
        mvc.perform(signed(save(JSON))).andExpect(status().isServiceUnavailable());
        mvc.perform(signed(save(JSON))).andExpect(status().isConflict());
        mvc.perform(signed(save(JSON))).andExpect(status().isServiceUnavailable());
        mvc.perform(signed(save("{\"cityId\":\"unknown\"}"))).andExpect(status().isBadRequest());
        verify(mapper, never()).insert(anyLong(), anyString(), anyString());
    }

    @Test
    void invalidOrMissingDetailStillAllowsDeletion() throws Exception {
        when(mapper.find(1, "Test-A")).thenReturn(null, ROW);
        when(verifier.lookup("Test-A")).thenReturn(null).thenThrow(new Favorites.VerificationUnavailable())
                .thenReturn(verified("Test-A", CITY));
        mvc.perform(signed(get(API + "/Test-A/detail"))).andExpect(status().isNotFound());
        for (String state : List.of("UNAVAILABLE", "RETRY")) {
            mvc.perform(signed(get(API + "/Test-A/detail"))).andExpect(jsonPath("$.availability").value(state))
                    .andExpect(jsonPath("$.place").value(org.hamcrest.Matchers.nullValue()));
        }
        mvc.perform(signed(get(API + "/Test-A/detail"))).andExpect(jsonPath("$.place.poiId").value("Test-A"))
                .andExpect(jsonPath("$.place.longitude").value(118.8));
        mvc.perform(signed(delete(API + "/Test-A"))).andExpect(status().isNoContent()).andExpect(content().string(""));
        verify(mapper).delete(1, "Test-A");
    }

    @Test
    void existingRecordKeepsTimeAndCityEvenWhenVerifierIsDown() throws Exception {
        when(mapper.find(1, "Test-A")).thenReturn(ROW);
        mvc.perform(signed(save(JSON))).andExpect(status().isOk()).andExpect(jsonPath("$.favorited").value(true))
                .andExpect(jsonPath("$.createdAt").value("2026-12-18T01:02:03.123Z"));
        mvc.perform(signed(save("{\"cityId\":\"320100\"}"))).andExpect(status().isConflict());
        var stale = new Favorites(mapper, Map::of, verifier);
        assertEquals(Favorites.Availability.UNAVAILABLE, stale.detail(1, "Test-A").availability());
        verifyNoInteractions(verifier);
    }

    @Test
    void acceptsTwentyIdsAndSixtyFourCharactersWithoutSplittingCommaValues() throws Exception {
        String id = "𠮷".repeat(64);
        String[] ids = java.util.stream.IntStream.range(0, 20).mapToObj(i -> "id," + i).toArray(String[]::new);
        ids[0] = id;
        when(mapper.status(1, List.of(ids))).thenReturn(List.of(id));
        mvc.perform(signed(get(API + "/status").param("poiId", ids)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.favoritePoiIds[0]").value(id));
        mvc.perform(signed(delete(API + "/" + id + "x"))).andExpect(status().isBadRequest());
        verify(mapper, never()).delete(anyLong(), anyString());
    }

    @Test
    void unrelatedUniqueKeyFailureIsNotSuccess() throws Exception {
        when(verifier.lookup("Test-A")).thenReturn(verified("Test-A", CITY));
        doThrow(new DuplicateKeyException("other")).when(mapper).insert(1, "Test-A", CITY);
        assertThrows(DuplicateKeyException.class, () -> service.put(1, "Test-A", CITY));
    }
}
