package com.commercesaas.identity.api;

import java.io.IOException;
import java.time.Clock;

import com.commercesaas.identity.application.GlobalIdentities;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.oauth2.client.oidc.userinfo.OidcUserService;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;
import org.springframework.session.web.http.DefaultCookieSerializer;
import org.springframework.session.web.http.SessionRepositoryFilter;
import org.springframework.transaction.TransactionException;
import org.springframework.web.filter.OncePerRequestFilter;

@Configuration(proxyBeanMethods = false)
class IdentitySecurity {
    @Bean
    Clock sessionClock() {
        return Clock.systemUTC();
    }

    @Bean
    OidcSettings oidcSettings(
            @Value("${OIDC_ISSUER_URI:}") String issuer,
            @Value("${OIDC_CLIENT_ID:}") String clientId,
            @Value("${OIDC_CLIENT_SECRET:}") String clientSecret,
            @Value("${APP_EXTERNAL_ORIGIN:}") String origin
    ) {
        return new OidcSettings(issuer, clientId, clientSecret, origin);
    }

    @Bean
    DefaultCookieSerializer identityCookieSerializer() {
        var cookie = new DefaultCookieSerializer();
        cookie.setCookieName(BrowserSession.COOKIE);
        cookie.setCookiePath("/");
        cookie.setUseHttpOnlyCookie(true);
        cookie.setUseSecureCookie(true);
        cookie.setSameSite("Lax");
        return cookie;
    }

    @Bean
    FilterRegistrationBean<OncePerRequestFilter> authenticationFailureBoundary() {
        var filter = new FilterRegistrationBean<OncePerRequestFilter>(new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                    throws IOException, ServletException {
                try {
                    chain.doFilter(request, response);
                } catch (ServletException | RuntimeException failure) {
                    if (!response.isCommitted() && dependencyUnavailable(failure)) {
                        response.reset();
                        AuthResponses.error(response, 503, "AUTH_UNAVAILABLE");
                    } else {
                        throw failure;
                    }
                }
            }
        });
        filter.setOrder(SessionRepositoryFilter.DEFAULT_ORDER - 1);
        return filter;
    }

    private boolean dependencyUnavailable(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof DataAccessException || cause instanceof TransactionException
                    || cause instanceof OidcFlow.ProviderUnavailable) {
                return true;
            }
        }
        return false;
    }

    @Bean
    SafeSessionContextRepository identityContexts() {
        var contexts = new SafeSessionContextRepository();
        contexts.setDisableUrlRewriting(true);
        return contexts;
    }

    @Bean
    HttpSessionCsrfTokenRepository identityCsrf() {
        var csrf = new HttpSessionCsrfTokenRepository();
        csrf.setHeaderName("X-CSRF-Token");
        return csrf;
    }

    @Bean
    OidcTransactions oidcTransactions(JdbcTemplate jdbc, Clock sessionClock) {
        return new OidcTransactions(jdbc, sessionClock);
    }

    @Bean
    OidcFlow oidcFlow(OidcSettings settings, OidcTransactions transactions, GlobalIdentities identities,
                     SafeSessionContextRepository contexts, HttpSessionCsrfTokenRepository csrf, Clock sessionClock) {
        return new OidcFlow(settings, transactions, identities, contexts, csrf, sessionClock);
    }

    @Bean
    SecurityFilterChain identityFilterChain(
            HttpSecurity http, OidcSettings settings, OidcTransactions transactions, GlobalIdentities identities,
            SafeSessionContextRepository contexts, HttpSessionCsrfTokenRepository csrf, OidcFlow oidc, Clock sessionClock
    ) throws Exception {
        http.securityContext(context -> context.securityContextRepository(contexts))
                .requestCache(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionFixation().changeSessionId())
                .csrf(config -> config.csrfTokenRepository(csrf))
                .addFilterBefore(new IdentitySessionFilter(identities, transactions, sessionClock, settings.origin()),
                        CsrfFilter.class)
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint((request, response, error) ->
                                AuthResponses.error(response, 401, "SESSION_REQUIRED"))
                        .accessDeniedHandler((request, response, error) ->
                                AuthResponses.error(response, 403, "CSRF_REJECTED")))
                .authorizeHttpRequests(access -> access
                        .requestMatchers(HttpMethod.GET, "/", "/assets/**", "/auth/login", OidcSettings.CALLBACK).permitAll()
                        .anyRequest().authenticated());

        if (settings.enabled()) {
            var oidcUsers = new OidcUserService();
            oidcUsers.setRetrieveUserInfo(request -> false);
            http.oauth2Login(login -> login.loginPage("/auth/login")
                    .clientRegistrationRepository(oidc.registrations())
                    .authorizedClientRepository(new OidcFlow.DiscardAuthorizedClients())
                    .redirectionEndpoint(callback -> callback.baseUri(OidcSettings.CALLBACK))
                    .authorizationEndpoint(endpoint -> endpoint
                            .authorizationRequestRepository(transactions)
                            .authorizationRequestResolver(new OAuth2AuthorizationRequestResolver() {
                                @Override
                                public OAuth2AuthorizationRequest resolve(HttpServletRequest request) {
                                    return null;
                                }

                                @Override
                                public OAuth2AuthorizationRequest resolve(HttpServletRequest request, String registration) {
                                    return null;
                                }
                            }))
                    .userInfoEndpoint(userInfo -> userInfo.oidcUserService(oidcUsers))
                    .successHandler(oidc::succeed)
                    .failureHandler((request, response, error) -> oidc.fail(request, response)));
        }

        return http.build();
    }
}
