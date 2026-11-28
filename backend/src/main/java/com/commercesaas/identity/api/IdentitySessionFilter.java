package com.commercesaas.identity.api;

import java.io.IOException;
import java.time.Clock;
import java.util.UUID;

import com.commercesaas.identity.application.GlobalIdentities;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

final class IdentitySessionFilter extends OncePerRequestFilter {
    private final GlobalIdentities identities;
    private final OidcTransactions transactions;
    private final Clock clock;
    private final String origin;

    IdentitySessionFilter(GlobalIdentities identities, OidcTransactions transactions, Clock clock, String origin) {
        this.identities = identities;
        this.transactions = transactions;
        this.clock = clock;
        this.origin = origin;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request, HttpServletResponse response, FilterChain chain
    ) throws IOException, ServletException {
        String path = request.getRequestURI();
        boolean loginNavigation = request.getMethod().equals("GET")
                && (path.equals("/auth/login") || path.equals(OidcSettings.CALLBACK));
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        boolean active = authentication instanceof UsernamePasswordAuthenticationToken && authentication.isAuthenticated();
        if (active) {
            var session = request.getSession(false);
            if (session == null || BrowserSession.isExpired(session, clock.instant())
                    || !identities.isActive(UUID.fromString(authentication.getName()))) {
                if (session != null) {
                    session.invalidate();
                }
                SecurityContextHolder.clearContext();
                active = false;
            }
        }
        if (loginNavigation && active) {
            if (path.equals(OidcSettings.CALLBACK)) {
                transactions.removeAuthorizationRequest(request, response);
            }
            AuthResponses.redirect(response, "/");
            return;
        }
        if (path.equals(OidcSettings.CALLBACK) && !request.getMethod().equals("GET")) {
            response.setHeader("Allow", "GET");
            response.setHeader("Cache-Control", "no-store");
            response.setStatus(405);
            return;
        }
        boolean tenantMutation = (path.equals("/api/tenants") || path.startsWith("/api/tenants/"))
                && isMutating(request.getMethod());
        if (!active && (tenantMutation || (request.getMethod().equals("POST") && path.equals("/api/auth/logout")))) {
            AuthResponses.error(response, 401, "SESSION_REQUIRED");
            return;
        }
        String csrf = request.getHeader("X-CSRF-Token");
        if (active && isMutating(request.getMethod())
                && (!origin.equals(request.getHeader("Origin")) || csrf == null || csrf.isBlank())) {
            AuthResponses.error(response, 403, "CSRF_REJECTED");
            return;
        }
        chain.doFilter(request, response);
    }

    private boolean isMutating(String method) {
        return !method.equals("GET") && !method.equals("HEAD")
                && !method.equals("OPTIONS") && !method.equals("TRACE");
    }
}
