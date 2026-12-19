package com.railflow.favorites;

import com.railflow.favorites.FavoriteMapper.Row;
import com.railflow.places.AmapPlaceSearch.Attraction;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;

/** Web registration is independent of retention approval and provider availability. */
public class Favorites {
    enum Availability { AVAILABLE, UNAVAILABLE, RETRY }
    record Verified(String cityId, Attraction place) {}
    record City(String cityId, String city, long count) {}
    record Item(String poiId, String cityId, String city, String createdAt, Availability availability, Attraction place) {}
    record Page(long total, long filteredTotal, List<City> cities, List<Item> items, String nextCursor) {}
    record Saved(String poiId, boolean favorited, String createdAt) {}
    record Status(List<String> favoritePoiIds) {}

    interface Verifier {
        // Exact ID lookup only. Null means conclusively missing, failure means retry later.
        Verified lookup(String poiId) throws VerificationUnavailable;
    }
    static final class VerificationUnavailable extends Exception {}

    static final class Failure extends RuntimeException {
        final HttpStatus status;
        final String code;

        Failure(HttpStatus status, String code, String message) {
            super(message);
            this.status = status;
            this.code = code;
        }
    }

    static Failure invalid() {
        return new Failure(HttpStatus.BAD_REQUEST, "INVALID_FAVORITE_REQUEST", "收藏参数或游标无效");
    }

    static Failure unavailable() {
        return new Failure(HttpStatus.SERVICE_UNAVAILABLE, "FAVORITES_UNAVAILABLE", "收藏服务暂不可用");
    }

    private static Failure missing() {
        return new Failure(HttpStatus.NOT_FOUND, "NOT_FOUND", "地点不存在或不可访问");
    }

    private static Failure conflict() {
        return new Failure(HttpStatus.CONFLICT, "FAVORITE_CITY_CONFLICT", "地点与所选城市不匹配");
    }

    private final FavoriteMapper mapper;
    private final Supplier<Map<String, String>> directory;
    private final Verifier verifier;
    private final FavoriteCursor cursors = new FavoriteCursor();

    Favorites(FavoriteMapper mapper, Supplier<Map<String, String>> directory, Verifier verifier) {
        this.mapper = mapper;
        this.directory = directory;
        this.verifier = verifier;
    }

    private void requireActive() {
        if (verifier == null) throw unavailable();
    }

    @Transactional(readOnly = true)
    public Page list(long owner, String cityId, String cursor, int limit) {
        requireActive();
        var position = cursors.decode(owner, cityId, cursor);
        var names = directory.get();
        var cities = mapper.counts(owner).stream()
                .map(c -> new City(c.cityId(), names.get(c.cityId()), c.count())).toList();
        if (cityId != null && !names.containsKey(cityId) && cities.stream().noneMatch(c -> cityId.equals(c.cityId()))) {
            throw invalid();
        }
        long total = cities.stream().mapToLong(City::count).sum();
        long filtered = cityId == null ? total : cities.stream().filter(c -> cityId.equals(c.cityId()))
                .mapToLong(City::count).sum();
        var rows = mapper.page(owner, cityId, position.time(), position.id(), limit + 1);
        var items = rows.stream().limit(limit).map(row -> {
            String name = names.get(row.cityId());
            return item(row, name, name == null ? Availability.UNAVAILABLE : Availability.RETRY, null);
        }).toList();
        String next = rows.size() > limit ? cursors.encode(owner, cityId, rows.get(limit - 1)) : null;
        return new Page(total, filtered, cities, items, next);
    }

    Status status(long owner, List<String> ids) {
        requireActive();
        return new Status(mapper.status(owner, ids));
    }

    Saved put(long owner, String id, String cityId) {
        requireActive();
        Row row = mapper.find(owner, id);
        if (row == null) {
            if (!directory.get().containsKey(cityId)) throw invalid();
            Verified verified;
            try {
                verified = verify(id);
            } catch (VerificationUnavailable failure) {
                throw unavailable();
            }
            if (verified == null) throw missing();
            if (!cityId.equals(verified.cityId())) throw conflict();
            try {
                mapper.insert(owner, id, cityId);
            } catch (DuplicateKeyException duplicate) {
                // Only an existing record for this owner and exact ID can resolve a concurrent insert.
                row = mapper.find(owner, id);
                if (row == null) throw duplicate;
            }
            if (row == null) row = mapper.find(owner, id);
            if (row == null) throw unavailable();
        }
        if (!row.cityId().equals(cityId)) throw conflict();
        return new Saved(id, true, row.createdAt().toInstant(ZoneOffset.UTC).toString());
    }

    void delete(long owner, String id) {
        requireActive();
        mapper.delete(owner, id);
    }

    Item detail(long owner, String id) {
        requireActive();
        Row row = mapper.find(owner, id);
        if (row == null) throw missing();
        String name = directory.get().get(row.cityId());
        if (name == null) return item(row, null, Availability.UNAVAILABLE, null);
        try {
            Verified verified = verify(id);
            if (verified == null || !row.cityId().equals(verified.cityId())) {
                return item(row, name, Availability.UNAVAILABLE, null);
            }
            return item(row, name, Availability.AVAILABLE, verified.place());
        } catch (VerificationUnavailable failure) {
            return item(row, name, Availability.RETRY, null);
        }
    }

    private Verified verify(String id) throws VerificationUnavailable {
        var result = verifier.lookup(id);
        if (result == null) return null;
        var p = result.place();
        if (p == null || !id.equals(p.poiId()) || p.name() == null || p.name().isBlank()
                || p.longitude() == null || p.latitude() == null || Math.abs(p.longitude().doubleValue()) > 180
                || Math.abs(p.latitude().doubleValue()) > 90 || result.cityId() == null || p.distanceMeters() != null) {
            throw new VerificationUnavailable();
        }
        return result;
    }

    private static Item item(Row row, String name, Availability availability, Attraction place) {
        return new Item(row.poiId(), row.cityId(), name, row.createdAt().toInstant(ZoneOffset.UTC).toString(), availability, place);
    }
}
