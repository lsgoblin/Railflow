package com.railflow.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

@EnabledIfEnvironmentVariable(named = "RAILFLOW_TEST_REGISTER", matches = "1")
@SpringBootTest
@ActiveProfiles("web")
@AutoConfigureMockMvc
class RegistrationDatabaseTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate db;

    private int register(String name, String secret) throws Exception {
        var response = mvc.perform(post("/api/auth/register").header("Origin", "http://localhost")
                .contentType("application/json").content(json.writeValueAsBytes(Map.of("account", name, "password", secret))))
                .andReturn().getResponse();
        if (response.getStatus() == 409) {
            assertEquals("ACCOUNT_EXISTS", json.readTree(response.getContentAsByteArray()).at("/error/code").asText());
        }
        return response.getStatus();
    }

    @Test
    void concurrentRegistrationKeepsOnlyWinningPassword() throws Exception {
        assertEquals("railflow_mvp_test", db.queryForObject("SELECT DATABASE()", String.class));
        String name = "行A" + UUID.randomUUID().toString().substring(0, 25);
        String lower = name.replace('A', 'a');
        String names = " FROM railflow_account WHERE login_name IN (?,?)";
        assertEquals(0, db.queryForObject("SELECT COUNT(*)" + names, Integer.class, name, lower));
        int racers = 6;
        var gate = new CyclicBarrier(racers);
        var pool = Executors.newFixedThreadPool(racers);
        var results = new ArrayList<Future<Integer>>();
        String secret = UUID.randomUUID().toString();
        try {
            for (int i = 0; i < racers; i++) {
                int index = i;
                results.add(pool.submit(() -> {
                    gate.await(10, TimeUnit.SECONDS);
                    return register(index % 2 == 0 ? name : "　" + name + " ", secret + index);
                }));
            }
            int winner = -1;
            for (int i = 0; i < racers; i++) {
                int status = results.get(i).get(30, TimeUnit.SECONDS);
                if (status == 201) {
                    assertEquals(-1, winner);
                    winner = i;
                } else assertEquals(409, status);
            }
            assertTrue(winner >= 0);
            assertEquals(1, db.queryForObject("SELECT COUNT(*)" + names, Integer.class, name, lower));
            String query = "SELECT password_hash FROM railflow_account WHERE login_name=?";
            String hash = db.queryForObject(query, String.class, name);
            assertTrue(new BCryptPasswordEncoder().matches(secret + winner, hash));
            assertEquals(409, register(name, UUID.randomUUID().toString()));
            assertTrue(hash.equals(db.queryForObject(query, String.class, name)));
            assertEquals(201, register(lower, secret));
            assertEquals(2, db.queryForObject("SELECT COUNT(*)" + names, Integer.class, name, lower));
        } finally {
            pool.shutdownNow();
            pool.awaitTermination(30, TimeUnit.SECONDS);
            db.update("DELETE" + names, name, lower);
            assertEquals(0, db.queryForObject("SELECT COUNT(*)" + names, Integer.class, name, lower));
        }
    }
}
