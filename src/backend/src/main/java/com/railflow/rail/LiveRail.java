package com.railflow.rail;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.Collectors;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
@Profile("web")
class LiveRail {
    static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    record Stamp(String source, OffsetDateTime queriedAt) {}
    record Reply(JsonNode data, Stamp stamp) {
        JsonNode rows(String field) {
            var rows = data.path(field);
            if (!rows.isArray()) throw new Failure("FORMAT");
            return rows;
        }
    }
    static class Failure extends RuntimeException {
        Failure(String code) { super(code); }
    }
    private final Map<String, Reply> cache = new LinkedHashMap<>();
    private final ConcurrentMap<String, CompletableFuture<Reply>> pending = new ConcurrentHashMap<>();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    private final ObjectMapper json;
    private final JdbcTemplate db;
    private final String key, url;
    private final int limit, spacing;
    private static final org.slf4j.Logger LOG = LoggerFactory.getLogger(LiveRail.class);

    LiveRail(ObjectMapper json, JdbcTemplate db, @Value("${APIZERO_API_KEY:}") String key,
             @Value("${APIZERO_TRAIN_URL:}") String url, @Value("${APIZERO_DAILY_LIMIT:20}") int limit,
             @Value("${APIZERO_QPS:5}") int qps) {
        this.json = json;
        this.db = db;
        this.key = key;
        this.url = url;
        this.limit = limit;
        spacing = (int) Math.ceil(1_000_000d / Math.max(1, qps));
    }

    // Planner dispatch is synchronous. Scope cancellation to its caller, never the shared cached response.
    private static final ThreadLocal<Runnable> guard = new ThreadLocal<>();

    static <T> T guarded(Runnable check, java.util.function.Supplier<T> query) {
        var previous = guard.get();
        guard.set(check);
        try { return query.get(); }
        finally { if (previous == null) guard.remove(); else guard.set(previous); }
    }

    private static void checkActive() {
        var check = guard.get();
        if (check != null) check.run();
    }

    Reply get(String type, Map<String,String> args) {
        checkActive();
        String query = "?type=" + type + new TreeMap<>(args).entrySet().stream()
                .map(e -> "&" + e.getKey() + "=" + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining());
        var mine = new CompletableFuture<Reply>();
        for (;;) {
            var other = pending.putIfAbsent(query, mine);
            if (other == null) break;
            LOG.info("rail {} joined", type);
            try { return other.join(); }
            catch (CancellationException cancelledLeader) { checkActive(); }
            catch (CompletionException e) { throw new Failure(e.getCause().getMessage()); }
        }
        try {
            var now = OffsetDateTime.now(ZONE);
            synchronized (cache) {
                cache.entrySet().removeIf(e -> expired(e.getValue(), now));
                var hit = cache.get(query);
                if (hit != null) {
                    LOG.info("rail {} hit", type);
                    mine.complete(hit);
                    return hit;
                }
            }
            var reply = fetch(type, query);
            synchronized (cache) {
                if (cache.size() >= 512) cache.remove(cache.keySet().iterator().next());
                cache.put(query, reply);
            }
            mine.complete(reply);
            return reply;
        } catch (com.railflow.common.ApiException revoked) {
            // No response was obtained. A still-authorized joiner can take over the unstarted dispatch.
            pending.remove(query, mine);
            mine.cancel(false);
            throw revoked;
        } catch (Exception ex) {
            if (ex instanceof InterruptedException) Thread.currentThread().interrupt();
            var failure = ex instanceof Failure f ? f : new Failure("UNAVAILABLE");
            LOG.warn("rail {} {}", type, failure.getMessage());
            mine.completeExceptionally(failure);
            throw failure;
        } finally {
            pending.remove(query, mine);
        }
    }

    static boolean expired(Reply reply, OffsetDateTime now) {
        var time = reply.stamp.queriedAt;
        int seconds = switch (reply.data.path("type").asText()) {
            case "station" -> 3600;
            case "stops", "code" -> 600;
            case "price" -> 300;
            case "transfer" -> 120;
            default -> 30;
        };
        return !time.toLocalDate().equals(now.toLocalDate()) || !time.plusSeconds(seconds).isAfter(now);
    }

    // One atomic reservation across web instances. Never hold a connection during HTTP.
    void reserve() throws InterruptedException {
        for (int i = 0; i < 31; i++) {
            checkActive();
            if (db.update("""
                    UPDATE rail_budget SET calls=IF(budget_day=DATE(UTC_TIMESTAMP()+INTERVAL 8 HOUR),calls,0)+1,
                      budget_day=DATE(UTC_TIMESTAMP()+INTERVAL 8 HOUR),
                      next_call=UTC_TIMESTAMP(6)+INTERVAL ? MICROSECOND
                    WHERE slot=1 AND next_call<=UTC_TIMESTAMP(6)
                      AND IF(budget_day=DATE(UTC_TIMESTAMP()+INTERVAL 8 HOUR),calls,0) < ?
                    """, spacing, limit) == 1) return;
            if (Boolean.TRUE.equals(db.queryForObject("""
                    SELECT budget_day=DATE(UTC_TIMESTAMP()+INTERVAL 8 HOUR) AND calls>=?
                    FROM rail_budget WHERE slot=1
                    """, Boolean.class, limit))) throw new Failure("QUOTA");
            Thread.sleep(50);
        }
        throw new Failure("RATE_LIMIT");
    }

    Reply fetch(String type, String query) throws InterruptedException {
        if (key.isBlank() || !url.equals("https://v1.apizero.cn/api/train")) throw new Failure("CONFIG");
        var request = HttpRequest.newBuilder(URI.create(url + query)).timeout(Duration.ofSeconds(6))
                .header("Authorization", "Bearer " + key).build();
        for (int attempt = 0; ; attempt++) {
            checkActive();
            reserve();
            checkActive();
            long start = System.nanoTime();
            try {
                var future = http.sendAsync(request, HttpResponse.BodyHandlers.ofByteArray());
                HttpResponse<byte[]> response;
                try {
                    response = future.get(6, TimeUnit.SECONDS);
                } catch (TimeoutException e) {
                    throw new HttpTimeoutException("timeout");
                } catch (ExecutionException e) {
                    if (e.getCause() instanceof IOException io) throw io;
                    throw new Failure("NETWORK");
                } finally {
                    future.cancel(true);
                }
                if (response.statusCode() >= 500 && attempt == 0) continue;
                return decode(type, response.statusCode(), response.body());
            } catch (IOException e) {
                if (attempt > 0) throw new Failure(e instanceof HttpTimeoutException ? "TIMEOUT" : "NETWORK");
            } finally {
                LOG.info("rail {} call {}ms", type, (System.nanoTime()-start)/1_000_000);
            }
        }
    }

    Reply decode(String type, int status, byte[] body) {
        if (status == 429) throw new Failure("RATE_LIMIT");
        if (status == 401 || status == 403) throw new Failure("AUTH");
        if (status == 402) throw new Failure("QUOTA");
        if (status != 200) throw new Failure("HTTP");
        JsonNode root;
        try { root = json.readTree(body); }
        catch (IOException e) { throw new Failure("FORMAT"); }
        if (!root.path("code").isIntegralNumber()) throw new Failure("FORMAT");
        if (root.path("code").asLong() != 0) {
            String msg = root.path("msg").asText();
            if (msg.matches(".*(余额|额度|次数不足).*")) throw new Failure("QUOTA");
            if (msg.matches(".*(频繁|限流).*")) throw new Failure("RATE_LIMIT");
            throw new Failure("PROVIDER");
        }
        var data = root.path("data");
        if (!type.equals(data.path("type").asText())) throw new Failure("FORMAT");
        return new Reply(data, new Stamp("ApiZero/" + type, OffsetDateTime.now(ZONE)));
    }
}
