package com.commercesaas.identity.api;

import java.time.Duration;
import java.time.Instant;

import jakarta.servlet.http.HttpSession;

public final class BrowserSession {
    static final Duration INACTIVITY = Duration.ofMinutes(30);
    static final Duration ABSOLUTE = Duration.ofHours(8);
    static final String COOKIE = "__Host-commerce_session";
    static final String EXPIRES_AT = BrowserSession.class.getName() + ".expiresAt";

    private BrowserSession() {
    }

    public static Instant expiresAt(HttpSession session) {
        return (Instant) session.getAttribute(EXPIRES_AT);
    }

    static boolean isExpired(HttpSession session, Instant now) {
        Instant expiresAt = expiresAt(session);
        return expiresAt == null || !now.isBefore(expiresAt);
    }
}
