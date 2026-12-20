package com.railflow.places;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.railflow.common.ApiException;
import com.railflow.common.ErrorCode;
import com.railflow.common.Params;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

@Service
@Profile("web")
public class AmapPlaceSearch {

    private static final URI AMAP_KEYWORD_SEARCH = URI.create("https://restapi.amap.com/v3/place/text");
    private static final int RESULT_LIMIT = 10;
    private static final int RADIUS_METERS = 5000;

    private final String key;
    private final ObjectMapper mapper;
    private final URI endpoint;
    private final Duration timeout;
    private final long minIntervalNanos;
    private final HttpClient client;
    private long nextRequestNanos = System.nanoTime();

    @Autowired
    public AmapPlaceSearch(@Value("${AMAP_WEB_SERVICE_KEY:}") String key, ObjectMapper mapper) {
        this(key, mapper, AMAP_KEYWORD_SEARCH, Duration.ofSeconds(5), Duration.ofSeconds(1));
    }

    AmapPlaceSearch(String key, ObjectMapper mapper, URI endpoint, Duration timeout, Duration minInterval) {
        this.key = key.strip();
        this.mapper = mapper;
        this.endpoint = endpoint;
        this.timeout = timeout;
        this.minIntervalNanos = minInterval.toNanos();
        this.client = HttpClient.newBuilder().connectTimeout(timeout).build();
    }

    public boolean configured() {
        return !key.isEmpty();
    }

    /** Only an explicit empty result establishes that an ID is missing. */
    public Attraction detail(String id) {
        var root = request(endpoint.resolve("detail"), "id=" + encode(id), null,
                Instant.now().plus(timeout), null);
        var pois = root.get("pois");
        var count = root.path("count");
        if (pois.isEmpty() && (count.isTextual() || count.isIntegralNumber()) && "0".equals(count.asText())) {
            return null;
        }
        if (pois.size() != 1 || !id.equals(pois.get(0).path("id").textValue())) {
            throw new ApiException(ErrorCode.PLACE_SEARCH_UNAVAILABLE);
        }
        var poi = pois.get(0);
        var place = readPlace(poi);
        if (place == null || place.city() == null || place.name().length() > 128
                || place.name().chars().anyMatch(Character::isISOControl)) {
            throw new ApiException(ErrorCode.PLACE_SEARCH_UNAVAILABLE);
        }
        return new Attraction(id, place.name(), place.city(), place.district(), place.address(),
                place.longitude(), place.latitude(), text(poi, "type"), null);
    }

    public Results search(String query) {
        var results = new LinkedHashMap<String, Place>();
        JsonNode pois = request(endpoint, "keywords=" + encode(query), 1, null, null).get("pois");
        for (JsonNode poi : pois) {
            Place place = readPlace(poi);
            if (place != null) {
                results.putIfAbsent(place.poiId(), place);
                if (results.size() == RESULT_LIMIT) break;
            }
        }
        if (!pois.isEmpty() && results.isEmpty()) throw new ApiException(ErrorCode.PLACE_SEARCH_UNAVAILABLE);
        return new Results("AMAP", "GCJ-02", List.copyOf(results.values()));
    }

    public Attractions attractions(String city, String q, String types, int page, Center center) {
        return page(city, q, types, page, center, null, null).result();
    }

    public record Page(Attractions result, Map<String, String> parents, boolean hasMore, boolean incomplete) {}

    public Page page(String city, String q, String types, int page, Center center, Instant deadline, Runnable dispatched) {
        city = Params.requireText(Params.trimUnicodeWhitespace(city), "city", 64);
        q = Params.trimUnicodeWhitespace(q);
        types = Params.trimUnicodeWhitespace(types);
        if (page < 1) throw new ApiException(ErrorCode.VALIDATION_FAILED, "页码须为正整数");
        String params = "city=" + encode(city) + "&citylimit=true";
        if (q != null && !q.isEmpty()) {
            params += "&keywords=" + encode(Params.requireText(q, "q", 64));
        } else if (types == null || types.isEmpty()) {
            types = "110000";
        }
        if (types != null && !types.isEmpty()) {
            if (!types.matches("[0-9]{6}")) throw new ApiException(ErrorCode.VALIDATION_FAILED, "类别码须为六位数字");
            params += "&types=" + types;
        }
        if (center != null) {
            params += "&location=" + center.longitude().toPlainString() + "," + center.latitude().toPlainString()
                    + "&radius=" + RADIUS_METERS + "&sortrule=distance";
        }
        JsonNode root = request(center == null ? endpoint : endpoint.resolve("around"), params, page, deadline, dispatched);
        JsonNode pois = root.get("pois");
        var parents = new LinkedHashMap<String, String>();
        boolean incomplete = false;
        var items = new LinkedHashMap<String, Attraction>();
        boolean hasCity = false;
        for (JsonNode poi : pois) {
            Place p = readPlace(poi);
            if (p == null || p.city() == null || p.poiId().length() > 64 || p.name().length() > 128
                    || p.name().chars().anyMatch(Character::isISOControl)
                    || p.poiId().chars().anyMatch(Character::isISOControl)) {
                incomplete = true;
                continue;
            }
            hasCity = true;
            if (!matchesCity(city, p.city())) continue;
            if (center != null && p.poiId().equals(center.poiId())) continue;
            Integer distance = center == null ? null : distanceMeters(center, p);
            if (distance != null && distance > RADIUS_METERS) continue;
            String parent = text(poi, "parent");
            if (parent != null && !parent.equals(p.poiId()) && !"0".equals(parent)) parents.putIfAbsent(p.poiId(), parent);
            items.putIfAbsent(p.poiId(), new Attraction(p.poiId(), p.name(), p.city(), p.district(), p.address(),
                    p.longitude(), p.latitude(), text(poi, "type"), distance));
            if (items.size() == RESULT_LIMIT) break;
        }
        if (!pois.isEmpty() && !hasCity) throw new ApiException(ErrorCode.PLACE_SEARCH_UNAVAILABLE);
        long count = root.path("count").asLong(-1);
        boolean more = count < 0 ? !pois.isEmpty() : count > (long) page * RESULT_LIMIT;
        return new Page(new Attractions("AMAP", "GCJ-02", city, center, List.copyOf(items.values())),
                Map.copyOf(parents), more, incomplete);
    }

    public static boolean matchesCity(String city, String actual) {
        return city.equals(actual) || (city + "市").equals(actual) || city.equals(actual + "市");
    }

    private static int distanceMeters(Center from, Place to) {
        double lat1 = Math.toRadians(from.latitude().doubleValue());
        double lat2 = Math.toRadians(to.latitude().doubleValue());
        double delta = Math.toRadians(to.longitude().doubleValue() - from.longitude().doubleValue());
        double a = Math.pow(Math.sin((lat2 - lat1) / 2), 2)
                + Math.cos(lat1) * Math.cos(lat2) * Math.pow(Math.sin(delta / 2), 2);
        return (int) Math.round(2 * 6371000 * Math.asin(Math.sqrt(Math.min(1, a))));
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private JsonNode request(URI target, String params, Integer page, Instant deadline, Runnable dispatched) {
        if (key.isEmpty()) {
            throw new ApiException(ErrorCode.PLACE_SEARCH_NOT_CONFIGURED);
        }
        URI uri = URI.create(target + "?key=" + encode(key) + "&" + params
                + (page == null ? "" : "&extensions=base&offset=" + RESULT_LIMIT + "&page=" + page));
        HttpRequest request = HttpRequest.newBuilder(uri).header("Accept", "application/json").build();
        reserveRequest(deadline);
        Duration remaining = deadline == null ? timeout : Duration.between(Instant.now(), deadline);
        if (remaining.toMillis() <= 0) throw new ApiException(ErrorCode.PLACE_SEARCH_TIMEOUT);
        if (dispatched != null) dispatched.run();
        HttpResponse<byte[]> response = fetch(request, remaining.compareTo(timeout) < 0 ? remaining : timeout);
        return switch (response.statusCode()) {
            case 200 -> parse(response.body());
            case 401, 403 -> throw new ApiException(ErrorCode.PLACE_SEARCH_PERMISSION_DENIED);
            case 429 -> throw new ApiException(ErrorCode.PLACE_SEARCH_QUOTA_EXCEEDED);
            case 408, 504 -> throw new ApiException(ErrorCode.PLACE_SEARCH_TIMEOUT);
            default -> throw new ApiException(ErrorCode.PLACE_SEARCH_UNAVAILABLE);
        };
    }

    private void reserveRequest(Instant deadline) {
        while (true) {
            long delay;
            synchronized (this) {
                long now = System.nanoTime();
                delay = nextRequestNanos - now;
                if (deadline != null && Duration.between(Instant.now(), deadline).toNanos() <= Math.max(0, delay))
                    throw new ApiException(ErrorCode.PLACE_SEARCH_TIMEOUT);
                if (delay <= 0) {
                    nextRequestNanos = now + minIntervalNanos;
                    return;
                }
            }
            if (deadline == null) throw new ApiException(ErrorCode.PLACE_SEARCH_RATE_LIMITED);
            try {
                TimeUnit.NANOSECONDS.sleep(delay);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new ApiException(ErrorCode.PLACE_SEARCH_UNAVAILABLE);
            }
        }
    }

    private HttpResponse<byte[]> fetch(HttpRequest request, Duration timeout) {
        var pending = client.sendAsync(request, HttpResponse.BodyHandlers.ofByteArray());
        try {
            return pending.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException ex) {
            pending.cancel(true);
            throw new ApiException(ErrorCode.PLACE_SEARCH_TIMEOUT);
        } catch (InterruptedException ex) {
            pending.cancel(true);
            Thread.currentThread().interrupt();
            throw new ApiException(ErrorCode.PLACE_SEARCH_UNAVAILABLE);
        } catch (ExecutionException ex) {
            if (ex.getCause() instanceof HttpTimeoutException) {
                throw new ApiException(ErrorCode.PLACE_SEARCH_TIMEOUT);
            }
            throw new ApiException(ErrorCode.PLACE_SEARCH_UNAVAILABLE);
        }
    }

    private JsonNode parse(byte[] body) {
        JsonNode root;
        try {
            root = mapper.readTree(body);
        } catch (IOException ex) {
            throw new ApiException(ErrorCode.PLACE_SEARCH_UNAVAILABLE);
        }
        if (root == null || !root.isObject()) {
            throw new ApiException(ErrorCode.PLACE_SEARCH_UNAVAILABLE);
        }
        if (!"1".equals(root.path("status").asText())) {
            throw new ApiException(providerError(root.path("infocode").asText()));
        }
        JsonNode pois = root.path("pois");
        if (!pois.isArray()) {
            throw new ApiException(ErrorCode.PLACE_SEARCH_UNAVAILABLE);
        }
        return root;
    }

    private static ErrorCode providerError(String infoCode) {
        return switch (infoCode) {
            case "10001", "10002", "10005", "10006", "10007", "10008", "10009", "10012", "10013", "10026", "10041" ->
                    ErrorCode.PLACE_SEARCH_PERMISSION_DENIED;
            case "10003", "10004", "10010", "10014", "10015", "10019", "10020", "10021", "10028", "10029", "10044", "10045" ->
                    ErrorCode.PLACE_SEARCH_QUOTA_EXCEEDED;
            default -> ErrorCode.PLACE_SEARCH_UNAVAILABLE;
        };
    }

    private static Place readPlace(JsonNode poi) {
        String id = text(poi, "id");
        String name = text(poi, "name");
        String location = text(poi, "location");
        if (id == null || name == null || location == null) {
            return null;
        }
        String[] coordinates = location.split(",", -1);
        if (coordinates.length != 2) {
            return null;
        }
        BigDecimal longitude = coordinate(coordinates[0], 180);
        BigDecimal latitude = coordinate(coordinates[1], 90);
        if (longitude == null || latitude == null) {
            return null;
        }
        return new Place(id, name, text(poi, "cityname"), text(poi, "adname"),
                text(poi, "address"), longitude, latitude);
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.path(field);
        return value.isTextual() && !value.textValue().isBlank() ? value.textValue().strip() : null;
    }

    private static BigDecimal coordinate(String text, int limit) {
        try {
            BigDecimal number = new BigDecimal(text.strip());
            return number.abs().compareTo(BigDecimal.valueOf(limit)) <= 0 ? number : null;
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    public record Results(String source, String coordinateSystem, List<Place> items) {
    }

    public record Center(String kind, String name, BigDecimal longitude, BigDecimal latitude, String poiId) {
        public Center {
            name = Params.requireText(Params.trimUnicodeWhitespace(name), "centerName", 128);
            if ("POI".equals(kind)) {
                poiId = Params.requireText(Params.trimUnicodeWhitespace(poiId), "poiId", 64);
            } else if (!"STATION".equals(kind) || poiId != null) {
                throw new ApiException(ErrorCode.VALIDATION_FAILED, "请确认查询中心类型");
            }
            longitude = rounded(longitude, 180);
            latitude = rounded(latitude, 90);
        }

        private static BigDecimal rounded(BigDecimal value, int limit) {
            if (value == null || value.abs().compareTo(BigDecimal.valueOf(limit)) > 0 || Math.abs((long)value.scale()) > 64) {
                throw new ApiException(ErrorCode.VALIDATION_FAILED, "请确认查询中心坐标");
            }
            return value.setScale(6, RoundingMode.HALF_UP);
        }
    }

    public record Attractions(String source, String coordinateSystem, String city, Center center, List<Attraction> items) {}

    public record Attraction(String poiId, String name, String city, String district, String address,
                             BigDecimal longitude, BigDecimal latitude, String category, Integer distanceMeters) {}

    public record Place(String poiId, String name, String city, String district, String address,
                        BigDecimal longitude, BigDecimal latitude) {
    }
}
