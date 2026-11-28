package com.commercesaas.identity.api;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.util.HexFormat;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.client.web.AuthorizationRequestRepository;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;

final class OidcTransactions implements AuthorizationRequestRepository<OAuth2AuthorizationRequest> {
    private static final String AUTHORIZATION = OidcTransactions.class.getName() + ".authorization";
    private static final Duration LIFETIME = Duration.ofMinutes(5);
    private final JdbcTemplate jdbc;
    private final Clock clock;

    OidcTransactions(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    @Override
    public OAuth2AuthorizationRequest loadAuthorizationRequest(HttpServletRequest request) {
        var session = request.getSession(false);
        if (session == null || !(session.getAttribute(AUTHORIZATION) instanceof OAuth2AuthorizationRequest pending)
                || !pending.getState().equals(request.getParameter("state"))) {
            return null;
        }
        return pending;
    }

    @Override
    public void saveAuthorizationRequest(
            OAuth2AuthorizationRequest authorization, HttpServletRequest request, HttpServletResponse response
    ) {
        if (authorization == null) {
            removeAuthorizationRequest(request, response);
            return;
        }
        var session = request.getSession();
        var now = clock.instant();
        jdbc.update("DELETE FROM commerce.oidc_transaction WHERE expires_at <= ?", Timestamp.from(now));
        jdbc.update("INSERT INTO commerce.oidc_transaction (state_hash, expires_at) VALUES (?, ?)",
                key(session.getId(), authorization.getState()), Timestamp.from(now.plus(LIFETIME)));
        session.setMaxInactiveInterval(Math.toIntExact(LIFETIME.toSeconds()));
        session.setAttribute(AUTHORIZATION, authorization);
    }

    @Override
    public OAuth2AuthorizationRequest removeAuthorizationRequest(HttpServletRequest request, HttpServletResponse response) {
        var pending = loadAuthorizationRequest(request);
        if (pending == null) {
            return null;
        }
        var session = request.getSession(false);
        session.removeAttribute(AUTHORIZATION);
        int consumed = jdbc.update("DELETE FROM commerce.oidc_transaction WHERE state_hash = ? AND expires_at > ?",
                key(session.getId(), pending.getState()), Timestamp.from(clock.instant()));
        return consumed == 1 ? pending : null;
    }

    private String key(String sessionId, String state) {
        try {
            var digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest((sessionId + ":" + state).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
    }
}
