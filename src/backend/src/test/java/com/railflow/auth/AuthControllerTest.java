package com.railflow.auth;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.railflow.auth.mapper.AccountMapper;
import com.railflow.common.GlobalExceptionHandler;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class AuthControllerTest {
    private static final String LOGIN_NAME = "fixture-account";
    private static final String ORIGIN = "http://localhost";
    private final ObjectMapper json = new ObjectMapper();
    private final AccountMapper mapper = mock(AccountMapper.class);
    private final Accounts accounts = new Accounts(mapper);
    private final org.springframework.test.web.servlet.MockMvc mvc =
            MockMvcBuilders.standaloneSetup(new AuthController(accounts, json))
                    .setControllerAdvice(new GlobalExceptionHandler()).build();

    @Test
    void createdPasswordCanAuthenticateOnlyExactlyAndNeverAppearsInIdentity() throws Exception {
        String password = " " + UUID.randomUUID() + " ";
        accounts.create("　" + LOGIN_NAME + " ", password);
        var hash = ArgumentCaptor.forClass(String.class);
        verify(mapper).insert(eq(LOGIN_NAME), hash.capture());
        assertFalse(password.equals(hash.getValue()));
        assertTrue(new BCryptPasswordEncoder().matches(password, hash.getValue()));
        when(mapper.find(LOGIN_NAME)).thenReturn(new AccountMapper.Credentials(1L, LOGIN_NAME, hash.getValue()));

        mvc.perform(post("/api/auth/login").header("Origin", ORIGIN).contentType("application/json")
                        .content(loginBody(LOGIN_NAME, password.strip())))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.error.code").value("INVALID_CREDENTIALS"));
        mvc.perform(post("/api/auth/login").header("Origin", ORIGIN).contentType("application/json")
                        .content(loginBody("missing-account", password)))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.error.code").value("INVALID_CREDENTIALS"));

        var login = mvc.perform(post("/api/auth/login").header("Origin", ORIGIN).contentType("application/json")
                        .content(loginBody(LOGIN_NAME, password)))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.id").value("1")).andExpect(jsonPath("$.account").value(LOGIN_NAME))
                .andReturn();
        assertFalse(login.getResponse().getContentAsString().contains(password));
        assertFalse(login.getResponse().getContentAsString().contains(hash.getValue()));
        var session = (MockHttpSession) login.getRequest().getSession(false);
        mvc.perform(get("/api/auth/session").session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("1"));
        mvc.perform(post("/api/auth/logout").header("Origin", "http://other.invalid").session(session))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/auth/session").session(session)).andExpect(status().isOk());
        mvc.perform(post("/api/auth/logout").header("Origin", ORIGIN).session(session)).andExpect(status().isNoContent());
        assertTrue(session.isInvalid());
        mvc.perform(get("/api/auth/session")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("AUTH_REQUIRED"));
    }

    @Test
    void loginDeniesCrossOriginAndRejectsInvalidUtf8ByteLength() throws Exception {
        String secret = UUID.randomUUID().toString();
        mvc.perform(post("/api/auth/login").header("Origin", "http://other.invalid").contentType("application/json")
                        .content(loginBody(LOGIN_NAME, secret)))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/auth/login").header("Origin", ORIGIN).contentType("application/json")
                        .content(loginBody(LOGIN_NAME, "中".repeat(25))))
                .andExpect(status().isUnprocessableEntity());
        org.mockito.Mockito.verify(mapper, org.mockito.Mockito.never()).find(anyString());
    }

    private org.springframework.test.web.servlet.ResultActions register(String body) throws Exception {
        return mvc.perform(post("/api/auth/register").header("Origin", ORIGIN).contentType("application/json")
                .content(body)).andExpect(header().string("Cache-Control", "no-store"));
    }

    @Test
    void registrationCreatesOnlyCredentialsAndPreservesGuest() throws Exception {
        var guest = new MockHttpSession();
        String secret = " " + "密".repeat(6) + " ";
        String name = "行𠀀A";
        var result = mvc.perform(post("/api/auth/register").session(guest).header("Origin", ORIGIN)
                        .contentType("application/json").content(loginBody("　" + name + "\u0085", secret)))
                .andExpect(status().isCreated()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().doesNotExist("Set-Cookie")).andReturn();
        org.junit.jupiter.api.Assertions.assertEquals(json.valueToTree(Map.of("account", name)),
                json.readTree(result.getResponse().getContentAsByteArray()));
        var hash = ArgumentCaptor.forClass(String.class);
        verify(mapper).insert(eq(name), hash.capture());
        assertTrue(new BCryptPasswordEncoder().matches(secret, hash.getValue()));
        assertFalse(guest.isInvalid());
        mvc.perform(get("/api/auth/session").session(guest)).andExpect(status().isUnauthorized());
        register(loginBody("旅_9-" + "𠀀".repeat(28), "密".repeat(24))).andExpect(status().isCreated());
        register(loginBody("ABC", "a".repeat(72))).andExpect(status().isCreated());
    }

    @Test
    void registrationRejectsInvalidFieldsAndBoundariesBeforeInsertion() throws Exception {
        String secret = UUID.randomUUID().toString();
        for (String name : List.of("", "　 ", "𠀀A", "a".repeat(33), "a b", "x@y", "a😀b", "Ａbc")) {
            register(loginBody(name, secret)).andExpect(status().isUnprocessableEntity());
        }
        for (String value : List.of("", "　 ".repeat(4), "😀".repeat(7), "a".repeat(73), "密".repeat(24) + "a")) {
            register(loginBody(LOGIN_NAME, value)).andExpect(status().isUnprocessableEntity());
        }
        var valid = loginBody(LOGIN_NAME, secret);
        for (String body : List.of("", "{", "null", "{}", "[]", "{\"account\":\"abc\"}", "{\"password\":123}",
                valid + "{}", valid.replace("{", "{\"account\":\"abc\","), valid.replace("{", "{\"role\":\"ADMIN\","),
                valid.replace("{", "{\"userId\":1,"), valid.replace("{", "{\"admin\":true,"), valid.replace("\""+secret+"\"", "12345678"))) {
            register(body).andExpect(status().isUnprocessableEntity())
                    .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"));
        }
        org.mockito.Mockito.verifyNoInteractions(mapper);
    }

    @Test
    void registrationCannotSwitchAccountsOrBypassOrigin() throws Exception {
        var request = new org.springframework.mock.web.MockHttpServletRequest();
        SessionAccess.signIn(request, new SessionAccess.Account(5, "old"));
        var existing = (MockHttpSession) request.getSession(false);
        var body = loginBody(LOGIN_NAME, UUID.randomUUID().toString());
        for (var call : List.of(post("/api/auth/register"), post("/api/auth/register").header("Origin", "https://other.invalid"),
                post("/api/auth/register").session(existing).header("Origin", ORIGIN))) {
            mvc.perform(call.contentType("application/json").content(body)).andExpect(status().isForbidden())
                    .andExpect(header().string("Cache-Control", "no-store")).andExpect(jsonPath("$.error.code").value("FORBIDDEN"));
        }
        mvc.perform(get("/api/auth/session").session(existing)).andExpect(jsonPath("$.id").value("5"));
        org.mockito.Mockito.verifyNoInteractions(mapper);
    }

    @Test
    void registrationRequiresJsonAndNoQueryParameters() throws Exception {
        String body = loginBody(LOGIN_NAME, UUID.randomUUID().toString());
        for (var call : List.of(post("/api/auth/register").contentType("text/plain"), post("/api/auth/register"),
                post("/api/auth/register?role=ADMIN").contentType("application/json"))) {
            mvc.perform(call.header("Origin", ORIGIN).content(body)).andExpect(status().isUnprocessableEntity())
                    .andExpect(header().string("Cache-Control", "no-store"))
                    .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"));
        }
        org.mockito.Mockito.verifyNoInteractions(mapper);
    }

    @Test
    void registrationReportsDuplicateSeparatelyAndHidesStorageDetails() throws Exception {
        var secret = UUID.randomUUID().toString();
        org.mockito.Mockito.doThrow(new DuplicateKeyException("private SQL " + secret))
                .doThrow(new DataAccessResourceFailureException("private SQL " + secret)).when(mapper).insert(anyString(), anyString());
        var duplicate = register(loginBody(LOGIN_NAME, secret)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("ACCOUNT_EXISTS"));
        var failure = register(loginBody(LOGIN_NAME, secret)).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error.code").value("DATABASE_UNAVAILABLE"));
        for (var result : List.of(duplicate, failure)) {
            var text = result.andReturn().getResponse().getContentAsString();
            assertFalse(text.contains(secret) || text.contains("SQL"));
        }
    }

    @Test
    void legacyShortPasswordAndNonPublicNameStillWork() throws Exception {
        String name = "旧@" + "名".repeat(62), secret = UUID.randomUUID().toString().substring(0, 1);
        accounts.create(name, secret);
        var hash = ArgumentCaptor.forClass(String.class);
        verify(mapper).insert(eq(name), hash.capture());
        when(mapper.find(name)).thenReturn(new AccountMapper.Credentials(2, name, hash.getValue()));
        mvc.perform(post("/api/auth/login").header("Origin", ORIGIN).contentType("application/json")
                .content(loginBody(name, secret))).andExpect(status().isOk());
    }

    private String loginBody(String name, String password) throws Exception {
        return json.writeValueAsString(Map.of("account", name, "password", password));
    }
}
