package com.commercesaas.identity.api;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.commercesaas.identity.application.GlobalIdentities;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.client.authentication.OAuth2AuthenticationToken;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class OidcFlowTest {
    private static final Instant NOW = Instant.parse("2026-07-01T12:00:00Z");
    private static final String ISSUER = "https://issuer.example";
    private final GlobalIdentities identities = mock(GlobalIdentities.class);
    private final OidcFlow flow = new OidcFlow(
            new OidcSettings(ISSUER, "commerce", "test-only", "https://commerce.example"),
            mock(OidcTransactions.class), identities, new SafeSessionContextRepository(),
            new HttpSessionCsrfTokenRepository(), Clock.fixed(NOW, ZoneOffset.UTC));

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void changedEmailKeepsTheIdAndSharedEmailDoesNotLinkSubjects() {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        when(identities.findActive(ISSUER, "first")).thenReturn(Optional.of(first));
        when(identities.findActive(ISSUER, "second")).thenReturn(Optional.of(second));

        assertEquals(first, authenticatedUser("first", "original@example.test"));
        assertEquals(first, authenticatedUser("first", "shared@example.test"));
        assertEquals(second, authenticatedUser("second", "shared@example.test"));
    }

    @Test
    void validProviderIdentityWithoutLocalEnrollmentDoesNotCreateAuthenticatedSession() {
        var request = new MockHttpServletRequest();
        var response = new MockHttpServletResponse();
        flow.succeed(request, response, externalAuthentication("unknown", "person@example.test"));
        assertEquals("/?auth=failed", response.getHeader("Location"));
        assertNull(request.getSession(false));
        assertNull(SecurityContextHolder.getContext().getAuthentication());
    }

    @Test
    void reauthenticationReplacesTheSessionAndItsAttributes() {
        UUID actor = UUID.randomUUID();
        when(identities.findActive(ISSUER, "first")).thenReturn(Optional.of(actor));
        var request = new MockHttpServletRequest();
        var response = new MockHttpServletResponse();
        var previous = request.getSession(true);
        String sessionId = previous.getId();
        previous.setAttribute("previousAuthenticationMarker", "old");
        previous.setAttribute(BrowserSession.EXPIRES_AT, NOW.plusSeconds(30));

        flow.succeed(request, response, externalAuthentication("first", "person@example.test"));

        var fresh = request.getSession(false);
        assertNotEquals(sessionId, fresh.getId());
        assertNull(fresh.getAttribute("previousAuthenticationMarker"));
        assertEquals(NOW.plus(BrowserSession.ABSOLUTE), BrowserSession.expiresAt(fresh));
        var context = (SecurityContext) fresh.getAttribute(
                HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY);
        assertEquals(actor.toString(), context.getAuthentication().getName());
    }

    private UUID authenticatedUser(String subject, String email) {
        var request = new MockHttpServletRequest();
        var response = new MockHttpServletResponse();
        flow.succeed(request, response, externalAuthentication(subject, email));

        var context = (SecurityContext) request.getSession(false).getAttribute(
                HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY);
        assertEquals("/", response.getHeader("Location"));
        assertEquals(NOW.plus(BrowserSession.ABSOLUTE), BrowserSession.expiresAt(request.getSession(false)));
        assertNull(context.getAuthentication().getCredentials());
        return UUID.fromString(context.getAuthentication().getName());
    }

    private OAuth2AuthenticationToken externalAuthentication(String subject, String email) {
        var token = OidcIdToken.withTokenValue("provider-id-token")
                .issuer(ISSUER).subject(subject).claim("email", email)
                .issuedAt(NOW).expiresAt(NOW.plusSeconds(60)).build();
        var user = new DefaultOidcUser(List.of(new SimpleGrantedAuthority("OIDC_USER")), token);
        return new OAuth2AuthenticationToken(user, user.getAuthorities(), "commerce");
    }
}
