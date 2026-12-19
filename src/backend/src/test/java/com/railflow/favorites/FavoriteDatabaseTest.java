package com.railflow.favorites;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Opt in with a fresh, loopback-only, disposable MySQL instance. Never reads the application's DB settings. */
@EnabledIfEnvironmentVariable(named = "RF48_FAVORITE_SCHEMA", matches = "rf48_[a-f0-9]{32}")
class FavoriteDatabaseTest {
    private static final String CITY = "320100";
    private static final String OTHER = "la-luang-prabang";
    private static final Map<String, String> CITIES = Map.of(CITY, "测试城", OTHER, "合成城");
    private static FavoriteMapper mapper;
    private static JdbcTemplate db;
    private static DriverManagerDataSource source;

    private static boolean ownsTables;

    @AfterAll
    static void cleanup() {
        if (!ownsTables) return;
        db.execute("DROP TABLE IF EXISTS attraction_favorite, saved_itinerary, railflow_account");
        assertTrue(db.queryForList("SHOW TABLES").isEmpty());
        ownsTables = false;
    }

    @BeforeAll
    static void setup() throws Exception {
        String schema = System.getenv("RF48_FAVORITE_SCHEMA");
        int port = Integer.parseInt(System.getenv("RF48_FAVORITE_PORT"));
        assertTrue(port > 10000 && port <= 65535);
        source = new DriverManagerDataSource("jdbc:mysql://127.0.0.1:" + port + "/" + schema
                + "?sslMode=DISABLED&allowPublicKeyRetrieval=true&connectTimeout=3000&socketTimeout=15000",
                "rf48", System.getenv("RF48_FAVORITE_PASSWORD"));
        db = new JdbcTemplate(source);
        assertEquals(schema, db.queryForObject("SELECT DATABASE()", String.class));
        Path expected = Path.of(System.getProperty("java.io.tmpdir"), schema, "data").toRealPath();
        assertEquals(expected, Path.of(db.queryForObject("SELECT @@datadir", String.class)).toRealPath());
        assertTrue(db.queryForList("SHOW TABLES").isEmpty());
        ownsTables = true;
        db.execute("CREATE TABLE railflow_account(id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY) ENGINE=InnoDB");
        db.update("INSERT INTO railflow_account(id) VALUES (1),(2),(3),(4),(5),(6),(7),(8)");
        applyFavoriteMigration();

        var config = new Configuration();
        config.setMapUnderscoreToCamelCase(true);
        config.addMapper(FavoriteMapper.class);
        var factory = new SqlSessionFactoryBean();
        factory.setDataSource(source);
        factory.setConfiguration(config);
        mapper = new SqlSessionTemplate(factory.getObject()).getMapper(FavoriteMapper.class);
    }

    private static void applyFavoriteMigration() {
        new ResourceDatabasePopulator(new ClassPathResource("db/migration/V5__attraction_favorite.sql")).execute(source);
    }

    private static Favorites service() {
        return new Favorites(mapper, () -> CITIES, id -> FavoriteControllerTest.verified(id, CITY));
    }

    @Test
    void eightContendingInsertsReturnOneOriginalTimestamp() throws Exception {
        var gate = new CyclicBarrier(8);
        var favorites = new Favorites(mapper, () -> CITIES, id -> {
            try {
                gate.await(15, TimeUnit.SECONDS);
            } catch (Exception error) {
                throw new AssertionError(error);
            }
            return FavoriteControllerTest.verified(id, CITY);
        });
        var pool = Executors.newFixedThreadPool(8);
        try {
            List<Future<Favorites.Saved>> writes = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                writes.add(pool.submit(() -> favorites.put(1, "Synthetic", CITY)));
            }
            var result = writes.get(0).get(30, TimeUnit.SECONDS);
            for (var write : writes) assertEquals(result, write.get(30, TimeUnit.SECONDS));
            assertEquals(result, service().put(1, "Synthetic", CITY));
            assertEquals(1, favorites.list(1, null, null, 10).total());
            assertEquals(409, assertThrows(Favorites.Failure.class,
                    () -> favorites.put(1, "Synthetic", OTHER)).status.value());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void sameTimeCaseSensitiveKeysetAndOwnerBoundCursor() {
        var favorites = service();
        for (String id : List.of("A", "a", "Z", "B")) {
            db.update("INSERT INTO attraction_favorite VALUES(2,?,?, '2026-12-18 03:00:00.123')",
                    id, id.equals("B") ? OTHER : CITY);
        }
        var first = favorites.list(2, CITY, null, 2);
        assertEquals(4, first.total());
        assertEquals(3, first.filteredTotal());
        assertEquals(2, first.cities().size());
        assertEquals(List.of("a", "Z"), first.items().stream().map(Favorites.Item::poiId).toList());
        String cursor = first.nextCursor();
        assertNotNull(cursor);
        favorites.delete(2, "Z");
        var last = favorites.list(2, CITY, cursor, 2);
        assertEquals(List.of("A"), last.items().stream().map(Favorites.Item::poiId).toList());
        assertNull(last.nextCursor());
        assertEquals(400, assertThrows(Favorites.Failure.class, () -> favorites.list(3, CITY, cursor, 2)).status.value());
        assertThrows(Favorites.Failure.class, () -> favorites.list(2, null, cursor, 2));
        assertThrows(Favorites.Failure.class, () -> favorites.list(2, OTHER, cursor, 2));
        assertThrows(Favorites.Failure.class, () -> favorites.list(2, CITY, cursor + "x", 2));
        assertEquals(List.of("a"), favorites.status(2, List.of("a", "missing")).favoritePoiIds());
        assertEquals(3, favorites.list(2, null, null, 20).items().size());
    }

    @Test
    void secondOwnerCannotReadOrCancelAndRepeatInstallPreservesRows() {
        var favorites = service();
        var saved = favorites.put(4, "shared", CITY);
        assertEquals(404, assertThrows(Favorites.Failure.class, () -> favorites.detail(5, "shared")).status.value());
        assertTrue(favorites.status(5, List.of("shared")).favoritePoiIds().isEmpty());
        assertTrue(favorites.list(5, null, null, 10).items().isEmpty());
        favorites.put(5, "shared", CITY);
        favorites.delete(5, "shared");
        favorites.delete(5, "shared");
        applyFavoriteMigration();
        assertEquals(saved, service().put(4, "shared", CITY));
        assertEquals(Favorites.Availability.AVAILABLE, service().detail(4, "shared").availability());
        assertEquals(0, favorites.list(4, OTHER, null, 10).filteredTotal());
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
                () -> mapper.insert(9999, "orphan", CITY));
    }

    @Test
    void httpSessionsShareOnlyTheirOwnFavoritesIndependentlyOfItineraries() throws Exception {
        var mvc = FavoriteControllerTest.mvc(service());
        String api = "/api/me/attraction-favorites";
        String header = "X-RailFlow-Account";
        var initial = FavoriteControllerTest.session(7);
        db.execute("CREATE TABLE saved_itinerary(owner_id BIGINT, id INT, PRIMARY KEY(owner_id,id))");
        db.update("INSERT INTO saved_itinerary VALUES (7,1)");
        mvc.perform(put(api + "/Test-7").session(initial).header(header, "7").header("Origin", "http://localhost")
                        .contentType("application/json").content("{\"cityId\":\"320100\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.favorited").value(true));
        initial.invalidate();
        assertEquals(1, db.update("DELETE FROM saved_itinerary WHERE owner_id=7 AND id=1"));
        var other = FavoriteControllerTest.session(8);
        mvc.perform(delete(api + "/Test-7").session(other).header(header, "8").header("Origin", "http://localhost"))
                .andExpect(status().isNoContent());
        mvc.perform(get(api + "/Test-7/detail").session(other).header(header, "8")).andExpect(status().isNotFound());
        var restored = FavoriteControllerTest.session(7);
        mvc.perform(get(api).session(restored).header(header, "7"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.items[0].availability").value("RETRY"));
        mvc.perform(get(api + "/Test-7/detail").session(restored).header(header, "7"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.place.poiId").value("Test-7"));
        mvc.perform(get(api + "/status").param("poiId", "Test-7").session(restored).header(header, "7"))
                .andExpect(jsonPath("$.favoritePoiIds[0]").value("Test-7"));
    }

    @Test
    void bothQueryPlansUseOwnerIndexes() {
        for (int i = 0; i < 240; i++) mapper.insert(6, "point-" + i, i % 2 == 0 ? CITY : OTHER);
        for (boolean filter : List.of(false, true)) {
            var plan = db.queryForMap("EXPLAIN SELECT poi_id, city_id, created_at FROM attraction_favorite "
                    + "WHERE user_id=6 " + (filter ? "AND city_id='320100' " : "")
                    + "ORDER BY created_at DESC, poi_id DESC LIMIT 11");
            assertEquals(filter ? "ix_favorite_city" : "ix_favorite_page", plan.get("key"), plan.toString());
        }
    }
}
