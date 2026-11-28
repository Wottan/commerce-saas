package com.commercesaas.tenancy;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.commercesaas.identity.application.GlobalIdentities;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static com.commercesaas.tenancy.TenancyModels.*;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = TenancyController.class,
        includeFilters = @ComponentScan.Filter(type = FilterType.REGEX,
                pattern = "com\\.commercesaas\\.identity\\.api\\.IdentitySecurity"),
        properties = {"APP_EXTERNAL_ORIGIN=https://commerce.example",
                "OIDC_ISSUER_URI=https://issuer.example", "OIDC_CLIENT_ID=commerce",
                "OIDC_CLIENT_SECRET=test-only"})
class TenancyControllerTest {
    private static final UUID ACTOR = UUID.fromString("10000000-0000-4000-8000-000000000001");
    private static final UUID TENANT = UUID.fromString("10000000-0000-4000-8000-000000000002");
    private static final UUID STORE = UUID.fromString("10000000-0000-4000-8000-000000000003");
    private static final String ORIGIN = "https://commerce.example";
    private static final String STORES = "/api/tenants/" + TENANT + "/stores";

    @Autowired
    MockMvc mvc;
    @MockitoBean
    TenancyService service;
    @MockitoBean
    GlobalIdentities identities;
    @MockitoBean
    JdbcTemplate jdbc;

    @Test
    void requiresSessionBeforeCsrfEvenForAnonymousOrExpiredMutation() throws Exception {
        mvc.perform(post(STORES))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("SESSION_REQUIRED"));
        mvc.perform(delete("/api/tenants/" + TENANT + "/memberships/" + ACTOR)
                        .session(session(Instant.EPOCH)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("SESSION_REQUIRED"));
        verifyNoInteractions(service);
    }

    @Test
    void rejectsOriginAndCsrfBeforeTenantLookup() throws Exception {
        when(identities.isActive(ACTOR)).thenReturn(true);
        for (String route : List.of(STORES, "/api/tenants/" + STORE + "/stores")) {
            mvc.perform(post(route).session(currentSession()).header("Origin", "https://untrusted.example")
                            .with(csrf().asHeader()))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("CSRF_REJECTED"));
            mvc.perform(post(route).session(currentSession()).header("Origin", ORIGIN)
                            .with(csrf().useInvalidToken().asHeader()))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("CSRF_REJECTED"));
        }
        verifyNoInteractions(service);
    }

    @Test
    void rejectsMalformedIdsAndUnexpectedAuthorityFields() throws Exception {
        when(identities.isActive(ACTOR)).thenReturn(true);
        mvc.perform(get("/api/tenants/1-1-1-1-1/context").session(currentSession()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        mvc.perform(get("/api/tenants").param("limit", "101").session(currentSession()))
                .andExpect(status().isBadRequest());
        mvc.perform(post(STORES).session(currentSession()).header("Origin", ORIGIN)
                        .with(csrf().asHeader()).contentType("text/plain").content("not-json"))
                .andExpect(status().isBadRequest())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        mvc.perform(post(STORES).session(currentSession()).header("Origin", ORIGIN)
                        .with(csrf().asHeader()).contentType("application/json")
                        .content("""
                                {"code":"A","name":"Main","tenantId":"unexpected"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        mvc.perform(put("/api/tenants/" + TENANT + "/memberships/" + ACTOR)
                        .session(currentSession()).header("Origin", ORIGIN)
                        .with(csrf().asHeader()).contentType("application/json").content("""
                                {"role":"OWNER"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        verifyNoInteractions(service);
    }

    @Test
    void returnsCreatedLocationAndUsesOnlyUrlTenant() throws Exception {
        when(identities.isActive(ACTOR)).thenReturn(true);
        when(service.createStore(ACTOR, TENANT, new StoreInput("A", "Main")))
                .thenReturn(new Store(STORE, "A", "Main"));
        mvc.perform(post(STORES).session(currentSession()).header("Origin", ORIGIN)
                        .header("X-Tenant-Id", STORE).with(csrf().asHeader())
                        .contentType("application/json").content("""
                                {"code":"A","name":" Main "}
                                """))
                .andExpect(status().isCreated())
                .andExpect(header().string("Location", STORES + "/" + STORE))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.id").value(STORE.toString()))
                .andExpect(jsonPath("$.tenantId").doesNotExist());
    }

    @Test
    void omitsCursorOnFinalPageAndUsesUniformNotFound() throws Exception {
        when(identities.isActive(ACTOR)).thenReturn(true);
        when(service.tenants(ACTOR, null, 25)).thenReturn(new Page<>(List.of(), null));
        when(service.context(ACTOR, TENANT)).thenThrow(TenancyFailure.notFound());
        mvc.perform(get("/api/tenants").session(currentSession()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty())
                .andExpect(jsonPath("$.nextAfter").doesNotExist());
        mvc.perform(get("/api/tenants/" + TENANT + "/context").session(currentSession()))
                .andExpect(status().isNotFound())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
    }

    private static MockHttpSession currentSession() {
        return session(Instant.now().plusSeconds(300));
    }

    private static MockHttpSession session(Instant expiresAt) {
        var session = new MockHttpSession();
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(ACTOR.toString(), null, List.of()));
        session.setAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY, context);
        session.setAttribute("com.commercesaas.identity.api.BrowserSession.expiresAt", expiresAt);
        return session;
    }
}
