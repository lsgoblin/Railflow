package com.railflow.favorites;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.railflow.auth.SameOrigin;
import com.railflow.auth.SessionAccess;
import com.railflow.common.ApiException;
import com.railflow.common.ErrorBody;
import com.railflow.common.ErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.Optional;
import java.util.Set;
import org.springframework.context.annotation.Profile;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("web")
@RequestMapping("/api/me/attraction-favorites")
public class FavoriteController {
    private final Optional<Favorites> service;
    private final ObjectReader reader;

    public FavoriteController(Optional<Favorites> service, ObjectMapper json) {
        this.service = service;
        reader = json.readerFor(JsonNode.class).with(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
                .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    }

    @ModelAttribute(value = "owner", binding = false)
    long owner(HttpServletRequest request, HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
        long owner = SessionAccess.requireAccount(request).id();
        var accounts = Collections.list(request.getHeaders("X-RailFlow-Account"));
        if (accounts.size() != 1 || !Long.toString(owner).equals(accounts.get(0))) {
            throw new ApiException(ErrorCode.AUTH_REQUIRED);
        }
        if ("PUT".equals(request.getMethod()) || "DELETE".equals(request.getMethod())) {
            SameOrigin.require(request);
        }
        return owner;
    }

    @GetMapping
    Favorites.Page list(@ModelAttribute("owner") Long owner, HttpServletRequest request) {
        var params = request.getParameterMap();
        if (!Set.of("cityId", "cursor", "limit").containsAll(params.keySet())
                || params.values().stream().anyMatch(values -> values.length != 1)) throw Favorites.invalid();
        String city = request.getParameter("cityId");
        if (city != null) checkId(city);
        String cursor = request.getParameter("cursor");
        if (cursor != null && !cursor.matches("[A-Za-z0-9_-]{50,512}")) throw Favorites.invalid();
        String limit = request.getParameter("limit");
        if (limit != null && !limit.matches("[1-9]|1[0-9]|20")) throw Favorites.invalid();
        return active().list(owner, city, cursor, limit == null ? 10 : Integer.parseInt(limit));
    }

    @GetMapping("/status")
    Favorites.Status status(@ModelAttribute("owner") Long owner, HttpServletRequest request) {
        String[] ids = request.getParameterValues("poiId");
        if (request.getParameterMap().size() != 1 || ids == null || ids.length == 0 || ids.length > 20) {
            throw Favorites.invalid();
        }
        for (String id : ids) checkId(id);
        return active().status(owner, Arrays.stream(ids).distinct().toList());
    }

    @GetMapping("/{poiId}/detail")
    Favorites.Item detail(@ModelAttribute("owner") Long owner, @PathVariable("poiId") String id,
                          HttpServletRequest request) {
        checkTarget(request, id);
        return active().detail(owner, id);
    }

    @PutMapping("/{poiId}")
    Favorites.Saved put(@ModelAttribute("owner") Long owner, @PathVariable("poiId") String id,
                        HttpServletRequest request, @RequestBody(required = false) byte[] body) {
        checkTarget(request, id);
        if (body == null || request.getContentType() == null
                || !MediaType.APPLICATION_JSON.isCompatibleWith(MediaType.parseMediaType(request.getContentType()))) {
            throw Favorites.invalid();
        }
        JsonNode command;
        try {
            command = reader.readTree(body);
        } catch (IOException invalid) {
            throw Favorites.invalid();
        }
        if (command == null || command.size() != 1 || !command.path("cityId").isTextual()) throw Favorites.invalid();
        String city = command.get("cityId").textValue();
        checkId(city);
        return active().put(owner, id, city);
    }

    @DeleteMapping("/{poiId}")
    ResponseEntity<Void> delete(@ModelAttribute("owner") Long owner, @PathVariable("poiId") String id,
                                HttpServletRequest request) {
        checkTarget(request, id);
        active().delete(owner, id);
        return ResponseEntity.noContent().build();
    }

    private Favorites active() {
        return service.orElseThrow(Favorites::unavailable);
    }

    private static void checkTarget(HttpServletRequest request, String id) {
        if (!request.getParameterMap().isEmpty()) throw Favorites.invalid();
        checkId(id);
    }

    private static void checkId(String id) {
        if (id == null || id.isBlank() || id.codePointCount(0, id.length()) > 64 || id.codePoints().anyMatch(c ->
                Character.isWhitespace(c) || Character.isSpaceChar(c) || Character.isISOControl(c)
                        || c == '/' || c == '\\')) throw Favorites.invalid();
    }

    @ExceptionHandler(Favorites.Failure.class)
    ResponseEntity<ErrorBody.Envelope> failure(Favorites.Failure failure) {
        return ResponseEntity.status(failure.status)
                .body(new ErrorBody.Envelope(new ErrorBody(failure.code, failure.getMessage())));
    }
}
