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
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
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
            MockMvcBuilders.standaloneSetup(new AuthController(accounts))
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

    private String loginBody(String name, String password) throws Exception {
        return json.writeValueAsString(Map.of("account", name, "password", password));
    }
}
