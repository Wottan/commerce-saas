package com.commercesaas.identity.api;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.sql.Timestamp;
import java.util.List;
import java.util.UUID;

import com.commercesaas.identity.application.GlobalIdentities;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = {SessionController.class, LoginController.class}, properties = {
        "OIDC_ISSUER_URI=https://issuer.example", "OIDC_CLIENT_ID=commerce",
        "OIDC_CLIENT_SECRET=test-only", "APP_EXTERNAL_ORIGIN=https://commerce.example"
})
@Import({IdentitySecurity.class, SessionControllerTest.FixedTime.class})
class SessionControllerTest {
    private static final String ORIGIN = "https://commerce.example";
    private static final Instant NOW = Instant.parse("2026-07-01T12:00:00Z");
    private static final UUID USER_ID = UUID.fromString("16c58aee-86bb-4f20-80f4-d0185de76272");

    @Autowired
    MockMvc mvc;
    @Autowired
    OidcTransactions transactions;
    @MockitoBean
    GlobalIdentities identities;
    @MockitoBean
    JdbcTemplate jdbc;

    @TestConfiguration(proxyBeanMethods = false)
    static class FixedTime {
        @Bean
        @Primary
        Clock authenticationTestClock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }
    }

    @Test
    void unauthenticatedSessionAndLogoutReturn401BeforeCsrfValidation() throws Exception {
        mvc.perform(get("/api/auth/session"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.code").value("SESSION_REQUIRED"));
        mvc.perform(post("/api/auth/logout"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SESSION_REQUIRED"));
        verifyNoInteractions(identities);
    }

    @Test
    void absoluteExpirationInvalidatesSessionAtTheBoundaryEvenIfRecentlyActive() throws Exception {
        var session = session(NOW);
        session.access();

        mvc.perform(get("/api/auth/session").session(session))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SESSION_REQUIRED"));
        assertTrue(session.isInvalid());
        verifyNoInteractions(identities);
    }

    @Test
    void activeSessionReturnsOnlyGlobalIdExpirationAndCsrf() throws Exception {
        when(identities.isActive(USER_ID)).thenReturn(true);
        mvc.perform(get("/api/auth/session").session(session(NOW.plusSeconds(1))).header("X-Tenant-Id", "another"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(USER_ID.toString()))
                .andExpect(jsonPath("$.absoluteExpiresAt").value("2026-07-01T12:00:01Z"))
                .andExpect(jsonPath("$.csrfToken").isNotEmpty())
                .andExpect(jsonPath("$.tenant").doesNotExist());
    }

    @Test
    void suspendedIdentityInvalidatesAnOtherwiseCurrentSession() throws Exception {
        var session = session(NOW.plusSeconds(60));
        mvc.perform(get("/api/auth/session").session(session))
                .andExpect(status().isUnauthorized());
        assertTrue(session.isInvalid());
    }

    @Test
    void logoutRejectsAbsentOrIncorrectCsrfAndUntrustedOrigin() throws Exception {
        when(identities.isActive(USER_ID)).thenReturn(true);
        mvc.perform(post("/api/auth/logout").session(session(NOW.plusSeconds(60))).header("Origin", ORIGIN))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("CSRF_REJECTED"));
        mvc.perform(post("/api/auth/logout").session(session(NOW.plusSeconds(60))).header("Origin", ORIGIN)
                        .with(csrf().useInvalidToken().asHeader()))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/auth/logout").session(session(NOW.plusSeconds(60))).header("Origin", "https://other.example")
                        .with(csrf().asHeader()))
                .andExpect(status().isForbidden());
    }

    @Test
    void logoutWithTrustedOriginAndCsrfInvalidatesSession() throws Exception {
        when(identities.isActive(USER_ID)).thenReturn(true);
        var session = session(NOW.plusSeconds(60));
        mvc.perform(post("/api/auth/logout").session(session).header("Origin", ORIGIN).with(csrf().asHeader()))
                .andExpect(status().isNoContent());
        assertTrue(session.isInvalid());
    }

    @Test
    void invalidCallbackWithoutStateFailsAndActiveSessionIgnoresAnotherCallback() throws Exception {
        mvc.perform(get(OidcSettings.CALLBACK).param("code", "unexpected").param("state", "unknown"))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", "/?auth=failed"));
        when(identities.isActive(USER_ID)).thenReturn(true);
        var session = session(NOW.plusSeconds(60));
        var pending = new MockHttpServletRequest();
        pending.setSession(session);
        pending.setParameter("state", "matching-state");
        var authorization = OAuth2AuthorizationRequest.authorizationCode()
                .authorizationUri("https://issuer.example/auth").clientId("commerce")
                .state("matching-state").build();
        transactions.saveAuthorizationRequest(authorization, pending, new MockHttpServletResponse());
        mvc.perform(get(OidcSettings.CALLBACK).param("code", "unexpected")
                        .param("state", "matching-state").session(session))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", "/"));
        verify(jdbc).update(contains("DELETE FROM commerce.oidc_transaction WHERE state_hash"),
                anyString(), any(Timestamp.class));
        assertNull(transactions.loadAuthorizationRequest(pending));
        mvc.perform(get("/api/auth/session").session(session)).andExpect(status().isOk());
    }

    private MockHttpSession session(Instant expiresAt) {
        var session = new MockHttpSession();
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(USER_ID.toString(), null, List.of()));
        session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, context);
        session.setAttribute(BrowserSession.EXPIRES_AT, expiresAt);
        return session;
    }
}
