package com.railflow.favorites;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@EnabledIfEnvironmentVariable(named = "RAILFLOW_TEST_REGISTER", matches = "1")
@SpringBootTest(properties = "railflow.favorites.retention-approved=true")
@ActiveProfiles("web")
@AutoConfigureMockMvc
class RegisteredFavoritesTest {
    private static final String API = "/api/me/attraction-favorites";
    private static final String ORIGIN = "http://localhost";
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate db;
    @Autowired ObjectMapper json;
    @MockBean Favorites.Verifier verifier;
    private final List<Long> created = new ArrayList<>();

    @AfterEach void cleanup() {
        for (long id : created) {
            db.update("DELETE FROM attraction_favorite WHERE user_id=?", id);
            db.update("DELETE FROM railflow_account WHERE id=?", id);
        }
    }

    record User(long id, MockHttpSession session) {
        MockHttpServletRequestBuilder asOwner(MockHttpServletRequestBuilder request) {
            return request.session(session).header("X-RailFlow-Account", Long.toString(id)).header("Origin", ORIGIN);
        }
    }

    private User register() throws Exception {
        String name = UUID.randomUUID().toString().replace("-", "");
        byte[] body = json.writeValueAsBytes(Map.of("account", name, "password", UUID.randomUUID().toString()));
        mvc.perform(post("/api/auth/register").header("Origin", ORIGIN).contentType("application/json").content(body))
                .andExpect(status().isCreated());
        long id = db.queryForObject("SELECT id FROM railflow_account WHERE login_name=?", Long.class, name);
        created.add(id);
        var login = mvc.perform(post("/api/auth/login").header("Origin", ORIGIN).contentType("application/json").content(body))
                .andExpect(status().isOk()).andReturn();
        return new User(id, (MockHttpSession) login.getRequest().getSession(false));
    }

    @Test void onlyTheRegisteredOwnerCanReadAndRemoveFavorites() throws Exception {
        assertEquals("railflow_mvp_test", db.queryForObject("SELECT DATABASE()", String.class));
        User a = register(), b = register();
        when(verifier.lookup("Test-A")).thenReturn(FavoriteControllerTest.verified("Test-A", "110000"));
        mvc.perform(a.asOwner(put(API + "/Test-A")).contentType("application/json").content("{\"cityId\":\"110000\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.favorited").value(true));
        mvc.perform(b.asOwner(get(API))).andExpect(jsonPath("$.total").value(0));
        mvc.perform(b.asOwner(get(API + "/Test-A/detail"))).andExpect(status().isNotFound());
        mvc.perform(get(API).session(b.session).header("X-RailFlow-Account", Long.toString(a.id)))
                .andExpect(status().isUnauthorized());
        mvc.perform(b.asOwner(delete(API + "/Test-A"))).andExpect(status().isNoContent());
        mvc.perform(a.asOwner(get(API))).andExpect(jsonPath("$.items[0].poiId").value("Test-A"));
        mvc.perform(a.asOwner(delete(API + "/Test-A"))).andExpect(status().isNoContent());
        mvc.perform(a.asOwner(get(API))).andExpect(jsonPath("$.total").value(0));
    }
}
