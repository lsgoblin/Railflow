package com.railflow.auth;

import com.railflow.common.ApiException;
import com.railflow.common.ErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

/** The owner of a private resource is taken from its trusted server-side record. */
public final class SessionAccess {
    private static final String ACCOUNT = SessionAccess.class.getName() + ".account";

    private SessionAccess() {}

    static void requireGuest(HttpServletRequest request) {
        if (account(request.getSession(false)) != null) throw new ApiException(ErrorCode.FORBIDDEN);
    }

    public static Account requireAccount(HttpServletRequest request) {
        Account account = account(request.getSession(false));
        if (account == null) throw new ApiException(ErrorCode.AUTH_REQUIRED);
        return account;
    }

    public static Account requireOwner(HttpServletRequest request, Long resourceOwnerId) {
        Account account = requireAccount(request);
        if (resourceOwnerId == null || account.id() != resourceOwnerId) {
            throw new ApiException(ErrorCode.NOT_FOUND, "内容不存在或不可访问");
        }
        return account;
    }

    public static String requestOwner(HttpServletRequest request) {
        return sessionOwner(request.getSession());
    }

    public static String sessionOwner(HttpSession session) {
        Account account = account(session);
        return account == null ? "guest:" + session.getId() : "account:" + account.id();
    }

    static void signIn(HttpServletRequest request, Account account) {
        // Rotate the session on login. Only anonymous, server-verified route references may follow it.
        var old = request.getSession(false);
        var choices = old!=null && account(old)==null ? old.getAttribute("com.railflow.rail.LiveOptions") : null;
        signOut(request);
        var session = request.getSession();
        session.setAttribute(ACCOUNT, account);
        if (choices!=null) session.setAttribute("com.railflow.rail.LiveOptions",choices);
    }

    static void signOut(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session == null) return;
        try {
            session.invalidate();
        } catch (IllegalStateException ignored) {
            // Another request has already ended this session.
        }
    }

    private static Account account(HttpSession session) {
        if (session == null) return null;
        try {
            return (Account) session.getAttribute(ACCOUNT);
        } catch (IllegalStateException ignored) {
            return null;
        }
    }

    public record Account(long id, String account) {}
}
