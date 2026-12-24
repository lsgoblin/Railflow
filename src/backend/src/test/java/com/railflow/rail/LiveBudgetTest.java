package com.railflow.rail;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import static org.junit.jupiter.api.Assertions.*;

class LiveBudgetTest {
    @Test void providerAndLocalFailuresStayDistinct() {
        var client = new LiveRail(new ObjectMapper(),null,"","",20,5);
        assertEquals("CONFIG",assertThrows(LiveRail.Failure.class,()->client.get("calendar",Map.of())).getMessage());
        for (int status : List.of(401,403,429,503)) {
            String reason = switch(status) { case 401,403 -> "AUTH"; case 429 -> "RATE_LIMIT"; default -> "HTTP"; };
            assertEquals(reason,assertThrows(LiveRail.Failure.class,
                    ()->client.decode("tickets",status,new byte[0])).getMessage());
        }
    }

    @Test
    @EnabledIfEnvironmentVariable(named="RAILFLOW_TEST_ITINERARIES",matches="1")
    void twoClientsOneRemainingReservation() throws Exception {
        var db = new JdbcTemplate(new DriverManagerDataSource(System.getenv("DB_URL"),System.getenv("DB_USERNAME"),
                System.getenv("DB_PASSWORD")));
        assertEquals("railflow_mvp_test",db.queryForObject("SELECT DATABASE()",String.class));
        String usage = "SELECT IF(budget_day=DATE(UTC_TIMESTAMP()+INTERVAL 8 HOUR),calls,0) FROM rail_budget WHERE slot=1";
        int limit = db.queryForObject(usage,Integer.class)+1;
        var start = new CountDownLatch(1);
        var futures = new ArrayList<CompletableFuture<String>>();
        for (int i=0;i<2;i++) {
            var client = new LiveRail(new ObjectMapper(),db,"","",limit,5);
            futures.add(CompletableFuture.supplyAsync(()->{
                try {
                    start.await();
                    client.reserve();
                    return "OK";
                } catch (LiveRail.Failure e) {
                    return e.getMessage();
                } catch (InterruptedException e) {
                    throw new AssertionError(e);
                }
            }));
        }
        start.countDown();
        assertEquals(List.of("OK","QUOTA"),futures.stream().map(CompletableFuture::join).sorted().toList());
        assertEquals(limit,db.queryForObject(usage,Integer.class));
    }
}
