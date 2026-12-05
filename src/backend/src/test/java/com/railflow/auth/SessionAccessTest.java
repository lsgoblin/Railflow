package com.railflow.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.railflow.common.ApiException;
import com.railflow.common.ErrorCode;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpSession;

class SessionAccessTest {
    @Test
    void privateResourcesAreVisibleOnlyToTheirOwner() {
        var alice = new MockHttpServletRequest();
        var bob = new MockHttpServletRequest();
        var guest = new MockHttpServletRequest();
        SessionAccess.signIn(alice, new SessionAccess.Account(1L, "fixture-alice"));
        SessionAccess.signIn(bob, new SessionAccess.Account(2L, "fixture-bob"));
        assertEquals(1L, SessionAccess.requireOwner(alice, 1L).id());
        assertEquals(2L, SessionAccess.requireOwner(bob, 2L).id());
        assertEquals(ErrorCode.NOT_FOUND, failure(() -> SessionAccess.requireOwner(bob, 1L)));
        assertEquals(ErrorCode.NOT_FOUND, failure(() -> SessionAccess.requireOwner(bob, null)));
        assertEquals(ErrorCode.AUTH_REQUIRED, failure(() -> SessionAccess.requireOwner(guest, 1L)));
        assertNotEquals(SessionAccess.requestOwner(alice), SessionAccess.requestOwner(bob));
        assertNotEquals(SessionAccess.requestOwner(guest), SessionAccess.requestOwner(new MockHttpServletRequest()));
    }

    @Test
    void expiryAndSignOutRequireAnotherLogin() {
        var request = new MockHttpServletRequest();
        String guest = SessionAccess.requestOwner(request);
        var identity = new SessionAccess.Account(1L, "fixture-alice");
        SessionAccess.signIn(request, identity);
        assertNotEquals(guest, SessionAccess.requestOwner(request));
        ((MockHttpSession) request.getSession()).invalidate();
        assertEquals(ErrorCode.AUTH_REQUIRED, failure(() -> SessionAccess.requireAccount(request)));
        SessionAccess.signIn(request, identity);
        assertEquals(identity, SessionAccess.requireAccount(request));
        SessionAccess.signOut(request);
        assertEquals(ErrorCode.AUTH_REQUIRED, failure(() -> SessionAccess.requireAccount(request)));
    }

    @Test
    void accountMutationsRequireTheExactOrigin() {
        var request = new MockHttpServletRequest();
        request.setServerName("127.0.0.1");
        request.setServerPort(8080);
        assertEquals(ErrorCode.FORBIDDEN, failure(() -> SameOrigin.require(request)));
        request.addHeader("Origin", "https://127.0.0.1:8080");
        assertEquals(ErrorCode.FORBIDDEN, failure(() -> SameOrigin.require(request)));
        request.removeHeader("Origin");
        request.addHeader("Origin", "http://127.0.0.1:8090");
        assertEquals(ErrorCode.FORBIDDEN, failure(() -> SameOrigin.require(request)));
        request.removeHeader("Origin");
        request.addHeader("Origin", "http://127.0.0.1:8080");
        SameOrigin.require(request);
    }

    private static ErrorCode failure(Runnable call) {
        return assertThrows(ApiException.class, call::run).code();
    }
}
