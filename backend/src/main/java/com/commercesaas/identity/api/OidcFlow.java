package com.commercesaas.identity.api;

import java.io.IOException;
import java.net.URI;
import java.time.Clock;
import java.util.List;
import java.util.UUID;

import com.commercesaas.identity.application.GlobalIdentities;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.client.OAuth2AuthorizedClient;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.ClientRegistrations;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestCustomizers;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizedClientRepository;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.util.function.SingletonSupplier;

final class OidcFlow {
    private static final String REGISTRATION = "commerce";
    private final OidcSettings settings;
    private final OidcTransactions transactions;
    private final GlobalIdentities identities;
    private final SafeSessionContextRepository contexts;
    private final CsrfTokenRepository csrf;
    private final Clock clock;
    private final ClientRegistrationRepository registrations;
    private final DefaultOAuth2AuthorizationRequestResolver resolver;

    OidcFlow(OidcSettings settings, OidcTransactions transactions, GlobalIdentities identities,
             SafeSessionContextRepository contexts, CsrfTokenRepository csrf, Clock clock) {
        this.settings = settings;
        this.transactions = transactions;
        this.identities = identities;
        this.contexts = contexts;
        this.csrf = csrf;
        this.clock = clock;
        var registration = SingletonSupplier.of(this::discover);
        this.registrations = id -> REGISTRATION.equals(id) ? registration.obtain() : null;
        this.resolver = new DefaultOAuth2AuthorizationRequestResolver(registrations, "/oauth2/authorization");
        this.resolver.setAuthorizationRequestCustomizer(OAuth2AuthorizationRequestCustomizers.withPkce());
    }

    ClientRegistrationRepository registrations() {
        return registrations;
    }

    void start(HttpServletRequest request, HttpServletResponse response) throws IOException {
        if (!settings.enabled()) {
            AuthResponses.error(response, 503, "AUTH_UNAVAILABLE");
            return;
        }
        var authorization = resolver.resolve(request, REGISTRATION);
        transactions.saveAuthorizationRequest(authorization, request, response);
        AuthResponses.redirect(response, authorization.getAuthorizationRequestUri());
    }

    void succeed(HttpServletRequest request, HttpServletResponse response, Authentication authentication) {
        var oidc = (OidcUser) authentication.getPrincipal();
        UUID userId = identities.findActive(oidc.getIssuer().toString(), oidc.getSubject()).orElse(null);
        if (userId == null) {
            fail(request, response);
            return;
        }

        // A stale JDBC session save addresses PRIMARY_ID. Replace the row on authentication.
        var previous = request.getSession(false);
        if (previous != null) {
            previous.invalidate();
        }
        var session = request.getSession(true);
        session.setMaxInactiveInterval(Math.toIntExact(BrowserSession.INACTIVITY.toSeconds()));
        session.setAttribute(BrowserSession.EXPIRES_AT, clock.instant().plus(BrowserSession.ABSOLUTE));
        csrf.saveToken(null, request, response);

        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(userId.toString(), null, List.of()));
        SecurityContextHolder.setContext(context);
        contexts.saveContext(context, request, response);
        AuthResponses.redirect(response, "/");
    }

    void fail(HttpServletRequest request, HttpServletResponse response) {
        SecurityContextHolder.clearContext();
        var session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        AuthResponses.redirect(response, "/?auth=failed");
    }

    private ClientRegistration discover() {
        try {
            var registration = ClientRegistrations.fromIssuerLocation(settings.issuer())
                    .registrationId(REGISTRATION)
                    .clientId(settings.clientId())
                    .clientSecret(settings.clientSecret())
                    .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                    .redirectUri(settings.origin() + OidcSettings.CALLBACK)
                    .scope("openid")
                    .build();
            var provider = registration.getProviderDetails();
            requireHttps(provider.getAuthorizationUri());
            requireHttps(provider.getTokenUri());
            requireHttps(provider.getJwkSetUri());
            return registration;
        } catch (RuntimeException failure) {
            throw new ProviderUnavailable();
        }
    }

    private void requireHttps(String uri) {
        var parsed = URI.create(uri);
        if (!"https".equals(parsed.getScheme()) || parsed.getHost() == null || parsed.getUserInfo() != null) {
            throw new IllegalArgumentException("OIDC endpoint must use HTTPS");
        }
    }

    static final class ProviderUnavailable extends RuntimeException {
    }

    static final class DiscardAuthorizedClients implements OAuth2AuthorizedClientRepository {
        @Override
        public <T extends OAuth2AuthorizedClient> T loadAuthorizedClient(
                String registrationId, Authentication principal, HttpServletRequest request
        ) {
            return null;
        }

        @Override
        public void saveAuthorizedClient(OAuth2AuthorizedClient client, Authentication principal,
                                         HttpServletRequest request, HttpServletResponse response) {
            // OIDC establishes identity. Commerce SaaS does not call downstream APIs with provider tokens.
        }

        @Override
        public void removeAuthorizedClient(String registrationId, Authentication principal,
                                           HttpServletRequest request, HttpServletResponse response) {
        }
    }
}
