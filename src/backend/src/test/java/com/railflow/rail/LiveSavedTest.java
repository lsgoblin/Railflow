package com.railflow.rail;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.railflow.auth.Accounts;
import java.util.*;
import java.time.*;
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
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("web")
@EnabledIfEnvironmentVariable(named="RAILFLOW_TEST_ITINERARIES",matches="1")
class LiveSavedTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired Accounts accounts;
    @Autowired JdbcTemplate db;
    @MockBean LivePlanner planner;

    @Test void aiAndManualUseSamePlanner() throws Exception {
        var plan = new LiveOptionsTest().plan("G1",300);
        when(planner.choices(any(),eq(true))).thenReturn(new ArrayList<>(List.of(plan)));
        var version = db.queryForObject("SELECT version_name FROM dataset_version WHERE id=(SELECT dataset_id FROM dataset_active)",String.class);
        var primary = Map.of("datasetVersion",version,"departureDate","2026-12-25",
                "nodes",List.of(Map.of("cityId","110000"),Map.of("cityId","310000")));
        var input = Map.of("requestId",UUID.randomUUID(),"itineraryVersion",3,"targetTrip",1,
                "operation","QUERY","boundary","QUERY_ONLY","primary",primary,
                "deadlineEpochMs",System.currentTimeMillis()+60000,"remainingCalls",4);
        var body = json.writeValueAsBytes(Map.of("turn",input,"seatType","二等座","availableOnly",true));
        var response = mvc.perform(post("/api/ai/rail-turn/live").contentType("application/json")
                .content(body)).andReturn().getResponse();
        assertEquals(200,response.getStatus());
        var result = json.readTree(response.getContentAsByteArray());
        assertEquals("QUERY_ONLY",result.path("boundary").asText());
        assertEquals("G1",result.at("/receipt/batch/candidates/0/plan/trains/0/trainCode").asText());
        verify(planner).choices(argThat(r -> r.availableOnly() && "二等座".equals(r.seatType())),eq(true));
    }

    @Test void guestLoginSaveReopen() throws Exception {
        assertEquals("railflow_mvp_test",db.queryForObject("SELECT DATABASE()",String.class));
        var guest = new MockHttpSession();
        var train = new LiveOptionsTest().plan("G1",300);
        when(planner.choices(any(),eq(true))).thenReturn(new ArrayList<>(List.of(train)));
        var response = mvc.perform(post("/api/live/options").session(guest).contentType("application/json")
                .content("""
                {"travelDate":"2026-12-25","nodes":[{"cityId":"110000"},{"cityId":"310000"}]}
                """)).andReturn().getResponse();
        assertEquals(200,response.getStatus());
        var choice = json.readTree(response.getContentAsByteArray()).at("/candidates/0/id").asText();
        var name = UUID.randomUUID().toString();
        var password = UUID.randomUUID().toString();
        accounts.create(name,password);
        var owner = db.queryForObject("SELECT id FROM railflow_account WHERE login_name=?",Long.class,name);
        try {
            var login = mvc.perform(post("/api/auth/login").session(guest).header("Origin","http://localhost")
                    .contentType("application/json").content(json.writeValueAsBytes(Map.of("account",name,"password",password))))
                    .andReturn();
            var session = (MockHttpSession)login.getRequest().getSession(false);
            assertNotNull(session);
            assertTrue(guest.isInvalid());
            var command = Map.of("operation","SAVE","clientRequestId",UUID.randomUUID(),
                    "selection",Map.of("liveSelection",choice));
            var save = mvc.perform(post("/api/itineraries").session(session).header("X-RailFlow-Account",owner)
                    .header("Origin","http://localhost").contentType("application/json")
                    .content(json.writeValueAsBytes(command))).andReturn().getResponse();
            assertEquals(200,save.getStatus());
            var id = json.readTree(save.getContentAsByteArray()).path("id").asText();
            var detail = mvc.perform(get("/api/itineraries/"+id).session(session).header("X-RailFlow-Account",owner))
                    .andReturn().getResponse();
            assertEquals(200,detail.getStatus());
            var snapshot = json.readTree(detail.getContentAsByteArray()).path("snapshot");
            assertEquals("G1",snapshot.at("/liveSegments/0/trainCode").asText());
            assertFalse(snapshot.toString().contains("availability"));
            assertFalse(snapshot.toString().contains("publishedPrice"));
            verify(planner,times(1)).choices(any(),eq(true));
        } finally {
            db.update("DELETE FROM itinerary_request WHERE owner_id=?",owner);
            db.update("DELETE FROM saved_itinerary WHERE owner_id=?",owner);
            db.update("DELETE FROM railflow_account WHERE id=?",owner);
        }
    }
}
