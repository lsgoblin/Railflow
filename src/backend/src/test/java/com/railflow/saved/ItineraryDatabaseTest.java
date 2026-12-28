package com.railflow.saved;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.railflow.auth.Accounts;
import com.railflow.rail.CityPlanner;
import com.railflow.rail.DatasetResolver;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

@EnabledIfEnvironmentVariable(named = "RAILFLOW_TEST_ITINERARIES", matches = "1")
@SpringBootTest
@ActiveProfiles("web")
@AutoConfigureMockMvc
class ItineraryDatabaseTest {
    static final String API = "/api/itineraries";
    @Autowired MockMvc mvc;
    @Autowired Accounts accounts;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate db;
    @Autowired CityPlanner planner;
    @Autowired DatasetResolver datasets;
    final List<Long> created = new ArrayList<>();

    record User(MockHttpSession session, String id) {}
    record Response(int status, JsonNode body) {}

    @BeforeEach
    void requireTestDatabase() {
        assertEquals("railflow_mvp_test", db.queryForObject("SELECT DATABASE()", String.class));
    }

    @AfterEach
    void cleanUpOwnAccounts() {
        for (long id : created) {
            db.update("DELETE FROM itinerary_request WHERE owner_id=?", id);
            db.update("DELETE FROM saved_itinerary WHERE owner_id=?", id);
            db.update("DELETE FROM railflow_account WHERE id=?", id);
        }
    }

    private User login(String name, String password) throws Exception {
        var login = mvc.perform(post("/api/auth/login").header("Origin", "http://localhost")
                .contentType("application/json").content(json.writeValueAsBytes(Map.of("account", name, "password", password))))
                .andReturn();
        assertEquals(200, login.getResponse().getStatus());
        return new User((MockHttpSession) login.getRequest().getSession(false),
                json.readTree(login.getResponse().getContentAsByteArray()).get("id").asText());
    }

    private User create(String name, String password) throws Exception {
        accounts.create(name, password);
        created.add(db.queryForObject("SELECT id FROM railflow_account WHERE login_name=?", Long.class, name));
        return login(name, password);
    }

    private User register(String name, String password) throws Exception {
        var response = mvc.perform(post("/api/auth/register").header("Origin", "http://localhost")
                .contentType("application/json").content(json.writeValueAsBytes(Map.of("account", name, "password", password))))
                .andReturn().getResponse();
        assertEquals(201, response.getStatus());
        created.add(db.queryForObject("SELECT id FROM railflow_account WHERE login_name=?", Long.class, name));
        return login(name, password);
    }

    private Response call(User user, MockHttpServletRequestBuilder request) {
        try {
            var response = mvc.perform(request.session(user.session()).header("X-RailFlow-Account", user.id()))
                    .andReturn().getResponse();
            return new Response(response.getStatus(), json.readTree(response.getContentAsByteArray()));
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private Response write(User user, ObjectNode command) {
        return call(user, post(API).header("Origin", "http://localhost").contentType("application/json")
                .content(command.toString()));
    }

    private ObjectNode command(String action) {
        return json.createObjectNode().put("clientRequestId", UUID.randomUUID().toString()).put("operation", action);
    }

    @Test
    void pagesUseTimeAndIdTogether() throws Exception {
        var user = create(UUID.randomUUID().toString(), UUID.randomUUID().toString());
        for (int i = 0; i < 21; i++) {
            db.update("INSERT INTO saved_itinerary(owner_id,id,version,name,route,departure_date,updated_at,snapshot) "
                    + "VALUES(?,?,1,?,?,'2026-12-13','2026-12-13 14:35:05.123','{}')",
                    user.id(), new UUID(0, i).toString(), "行程" + i, "京津");
        }
        var first = call(user, get(API)).body();
        assertEquals(20, first.path("items").size());
        assertTrue(first.path("hasMore").asBoolean());
        var last = first.at("/items/19");
        assertEquals("行程1", last.path("name").asText());
        var second = call(user, get(API).param("before", last.path("updatedAt").asText())
                .param("cursor", last.path("id").asText())).body();
        assertEquals(1, second.path("items").size());
        assertFalse(second.path("hasMore").asBoolean());
        assertEquals("行程0", second.at("/items/0/name").asText());
    }

    @Autowired com.railflow.rail.AiRailTools railTools;

    @Test
    void simulatedDayMatchesRailToolAndSavedSnapshot() throws Exception {
        var active = datasets.resolveActive().row();
        var request = new CityPlanner.Request(active.versionName, "2027-02-13", null, null, List.of(
                new CityPlanner.NodeInput("110000", null, "VNP", null),
                new CityPlanner.NodeInput("310000", "AOH", null, null)));
        var plan = planner.plan(request);
        assertEquals(0, plan.dateOffsetDays());
        assertEquals("SIMULATED_A2", plan.legs().get(0).trains().get(0).trip().calendarSource());
        var turn = railTools.open("day14", 1, com.railflow.rail.AiRailTools.Operation.QUERY,
                com.railflow.rail.AiRailTools.Boundary.QUERY_ONLY, active.versionName, java.util.Set.of(),
                () -> 1L, () -> {}, tool -> {});
        turn.authorizeRail(request, null, List.of());
        var receipt = turn.plan(0);
        assertEquals(plan,receipt.plan());
        var user = create(UUID.randomUUID().toString(),UUID.randomUUID().toString());
        var save = command("SAVE");
        var selection = save.putObject("selection");
        selection.set("conditions",json.valueToTree(request));
        selection.set("plan",json.valueToTree(plan));
        var fake = save.deepCopy().put("clientRequestId", UUID.randomUUID().toString());
        ((ObjectNode) fake.at("/selection/plan/legs/0/trains/0/trip")).put("calendarSource","ORIGINAL");
        assertEquals(422,write(user,fake).status());
        var response=write(user,save);
        assertEquals(200,response.status(),response.body()::toString);
        var opened=call(user,get(API+"/"+response.body().get("id").asText())).body();
        assertEquals("SIMULATED_A2",opened.at("/snapshot/plan/legs/0/trains/0/trip/calendarSource").asText());
        assertEquals("2027-02-13",opened.at("/snapshot/conditions/referenceDate").asText());
    }

    @Test
    void replayAndManageAcrossSessions() throws Exception {
        String name = UUID.randomUUID().toString().replace("-", ""), password = UUID.randomUUID().toString();
        var a = register(name, password);
        var otherWindow = login(name, password);
        var b = register(UUID.randomUUID().toString().replace("-", ""), password);
        assertEquals(401, mvc.perform(get(API)).andReturn().getResponse().getStatus());
        assertEquals(401, call(new User(b.session(), a.id()), get(API)).status());
        assertEquals(403, call(a, post(API).contentType("application/json").content("{}")).status());

        String version = datasets.resolveActive().row().versionName;
        var request = new CityPlanner.Request(version, "2026-12-24", "2026-11-16", java.math.BigDecimal.valueOf(40), List.of(
                new CityPlanner.NodeInput("110000", null, "VNP", null),
                new CityPlanner.NodeInput("120000", null, null, java.math.BigDecimal.valueOf(2)),
                new CityPlanner.NodeInput("310000", null, null, null)), new CityPlanner.DepartureWindow("07:00", null));
        var candidates = planner.comparablePlans(request).candidates();
        assertTrue(candidates.size() > 1);
        var save = command("SAVE");
        ObjectNode selection = save.putObject("selection").put("preference", "少换乘").put("explanation", "直达");
        selection.set("conditions", json.valueToTree(request));
        selection.set("plan", json.valueToTree(candidates.get(1).plan()));
        var retry = CompletableFuture.supplyAsync(() -> write(otherWindow, save));
        var response = write(a, save);
        assertEquals(200, response.status(), response.body()::toString);
        assertEquals(response, retry.join());
        String id = response.body().get("id").asText();
        String receipt = API + "/requests/" + save.get("clientRequestId").asText();
        assertEquals(response, call(a, get(receipt)));
        assertEquals(404, call(b, get(receipt)).status());
        assertEquals(409, write(a, save.deepCopy().put("operation", "DELETE")).status());
        assertEquals(1, call(a, get(API)).body().get("items").size());
        assertEquals(0, call(b, get(API)).body().get("items").size());
        String path = API + "/" + id;
        assertEquals(404, call(b, get(path)).status());
        var opened = call(otherWindow, get(path)).body();
        var snapshot = opened.path("snapshot");
        assertEquals(json.readTree(selection.get("plan").toString()), snapshot.path("plan"));
        assertEquals("少换乘", snapshot.path("preference").asText());
        assertEquals(json.readTree(json.writeValueAsBytes(request)), snapshot.path("conditions"));
        assertTrue(snapshot.path("geometry").size() >= 2);
        assertEquals(3, snapshot.path("cities").size());
        assertEquals("2026-11-18", snapshot.at("/plan/legs/1/trains/0/referenceServiceDate").asText());
        assertFalse(opened.path("needsRecalculation").asBoolean(true));
        for (var op : List.of("SAVE", "RENAME", "DELETE")) {
            assertEquals(404, write(b, command(op).put("id", id).put("baseVersion", 1)).status());
        }
        ObjectNode rename = command("RENAME").put("id", id).put("baseVersion", 1).put("name", "京津");
        ObjectNode competing = command("RENAME").put("id", id).put("baseVersion", 1).put("name", "出差");
        var parallel = CompletableFuture.supplyAsync(() -> write(otherWindow, competing));
        var renamed = write(a, rename);
        var statuses = List.of(renamed.status(), parallel.join().status());
        assertTrue(statuses.containsAll(List.of(200, 409)));
        ObjectNode update = save.deepCopy().put("clientRequestId", UUID.randomUUID().toString()).put("id", id)
                .put("baseVersion", 1);
        assertEquals(409, write(a, update).status());
        update.put("baseVersion", 2);
        ((ObjectNode) update.at("/selection/plan")).put("departureDate", "2027-02-01");
        assertEquals(422, write(a, update).status());
        ((ObjectNode) update.get("selection")).set("plan", json.valueToTree(candidates.get(0).plan()));
        assertEquals(3, write(a, update).body().path("version").asInt());
        assertEquals(1, call(a, get(API)).body().get("items").size());
        db.update("UPDATE saved_itinerary SET snapshot=JSON_SET(snapshot,'$.dataset.version','older') WHERE owner_id=? AND id=?", a.id(), id);
        assertTrue(call(a, get(path)).body().path("needsRecalculation").asBoolean());
        var delete = command("DELETE").put("id", id).put("baseVersion", 2);
        assertEquals(409, write(a, delete).status());
        delete.put("baseVersion", 3);
        assertTrue(write(a, delete).body().path("deleted").asBoolean());
        assertEquals(404, call(a, get(path)).status());
        assertEquals(response, write(a, save));
        assertEquals(0, call(a, get(API)).body().get("items").size());
    }
}
