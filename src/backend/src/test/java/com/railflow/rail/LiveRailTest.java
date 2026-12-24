package com.railflow.rail;

import org.junit.jupiter.api.Test;
import com.fasterxml.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;

class LiveRailTest {
    final LiveRail api = new LiveRail(new ObjectMapper(), null, "", "", 20, 5);
    @Test void offline() {
        var offline = new LiveRail(new ObjectMapper(),null,"test","https://v1.apizero.cn/api/train",20,5) {
            @Override Reply fetch(String type, String query) { throw new Failure("NETWORK"); }
        };
        for (int i=0;i<2;i++) assertEquals("NETWORK",assertThrows(LiveRail.Failure.class,
                () -> offline.get("tickets",java.util.Map.of())).getMessage());
    }

    @Test void shared() throws Exception {
        var calls = new java.util.concurrent.atomic.AtomicInteger();
        var cached = new LiveRail(new ObjectMapper(),null,"","",20,5) {
            @Override Reply fetch(String type, String query) throws InterruptedException {
                calls.incrementAndGet();
                Thread.sleep(80);
                return decode(type,200,"{\"code\":0,\"data\":{\"type\":\"tickets\",\"trains\":[]}}".getBytes());
            }
        };
        var first = java.util.concurrent.CompletableFuture.supplyAsync(() -> cached.get("tickets",java.util.Map.of()));
        var second = cached.get("tickets",java.util.Map.of());
        assertSame(first.get(),second);
        assertSame(second,cached.get("tickets",java.util.Map.of()));
        cached.get("tickets",java.util.Map.of("date","2026-12-26"));
        assertEquals(2,calls.get());
    }

    @Test void errorsAndEmpty() {
        assertEquals("RATE_LIMIT", assertThrows(LiveRail.Failure.class,
                () -> api.decode("tickets",429,new byte[0])).getMessage());
        assertEquals("QUOTA", assertThrows(LiveRail.Failure.class,
                () -> api.decode("tickets",200,"{\"code\":1,\"msg\":\"额度不足\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8))).getMessage());
        var reply = api.decode("tickets",200,"{\"code\":0,\"data\":{\"type\":\"tickets\",\"trains\":[]}}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertTrue(reply.rows("trains").isEmpty());
        assertFalse(LiveRail.expired(reply,reply.stamp().queriedAt().plusSeconds(29)));
        assertTrue(LiveRail.expired(reply,reply.stamp().queriedAt().plusSeconds(30)));
    }
}
