package com.railflow.auth;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.railflow.common.ApiException;
import com.railflow.common.ErrorBody;
import com.railflow.common.ErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Map;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("web")
@RequestMapping("/api/auth")
class AuthController {
    private final Accounts accounts;
    private final ObjectReader registration;

    AuthController(Accounts accounts, ObjectMapper json) {
        this.accounts = accounts;
        registration = json.readerFor(JsonNode.class).with(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
                .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    }

    @PostMapping("/register")
    ResponseEntity<Map<String, String>> register(HttpServletRequest request, HttpServletResponse response) {
        noStore(response);
        SameOrigin.require(request);
        SessionAccess.requireGuest(request);
        JsonNode body;
        try {
            if (request.getQueryString() != null || request.getContentType() == null
                    || !MediaType.APPLICATION_JSON.includes(MediaType.parseMediaType(request.getContentType()))) {
                throw new ApiException(ErrorCode.VALIDATION_FAILED);
            }
            body = registration.readTree(request.getInputStream());
        } catch (IOException | IllegalArgumentException invalid) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED);
        }
        if (body == null || body.size() != 2 || !body.path("account").isTextual() || !body.path("password").isTextual()) {
            throw new ApiException(ErrorCode.VALIDATION_FAILED);
        }
        String name = accounts.register(body.get("account").textValue(), body.get("password").textValue());
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("account", name));
    }

    @PostMapping(path = "/login", consumes = MediaType.APPLICATION_JSON_VALUE)
    Identity login(@RequestBody JsonNode body, HttpServletRequest request, HttpServletResponse response) {
        noStore(response);
        SameOrigin.require(request);
        SessionAccess.Account account = accounts.authenticate(body.path("account").textValue(),
                body.path("password").textValue());
        SessionAccess.signIn(request, account);
        return Identity.from(account);
    }

    @GetMapping("/session")
    Identity session(HttpServletRequest request, HttpServletResponse response) {
        noStore(response);
        // Public generation, not the Session ID. Detect guest-to-guest expiry on tab focus too.
        var session = request.getSession();
        synchronized (org.springframework.web.util.WebUtils.getSessionMutex(session)) {
            String key = AuthController.class.getName()+".generation";
            if (session.getAttribute(key)==null) session.setAttribute(key,java.util.UUID.randomUUID().toString());
            response.setHeader("X-RailFlow-Generation",session.getAttribute(key).toString());
        }
        return Identity.from(SessionAccess.requireAccount(request));
    }

    @PostMapping("/logout")
    ResponseEntity<Void> logout(HttpServletRequest request, HttpServletResponse response) {
        noStore(response);
        SameOrigin.require(request);
        SessionAccess.signOut(request);
        return ResponseEntity.noContent().build();
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<ErrorBody.Envelope> unreadable() {
        var code = ErrorCode.VALIDATION_FAILED;
        return ResponseEntity.status(code.httpStatus()).cacheControl(CacheControl.noStore())
                .body(ErrorBody.of(code, code.defaultMessage()));
    }

    private static void noStore(HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, CacheControl.noStore().getHeaderValue());
    }

    record Identity(String id, String account) {
        static Identity from(SessionAccess.Account account) {
            return new Identity(Long.toString(account.id()), account.account());
        }
    }
}
