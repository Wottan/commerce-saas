package com.commercesaas.identity.api;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.security.oauth2.client.authentication.OAuth2LoginAuthenticationToken;
import org.springframework.security.oauth2.client.oidc.authentication.OidcAuthorizationCodeAuthenticationProvider;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.endpoint.OAuth2AccessTokenResponse;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationExchange;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationResponse;
import org.springframework.security.oauth2.core.oidc.user.DefaultOidcUser;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class OidcTokenValidationTest {
    private static final String ISSUER = "https://id.example.test";
    private static final String CLIENT = "commerce";
    private static final String CALLBACK = "https://commerce.example.test/login/oauth2/code/commerce";
    private static final String NONCE = "synthetic-request-nonce";
    private static final String KEY_ID = "test-key";
    private static RSAKey trustedKey;
    private static RSAKey otherKey;
    private static HttpServer jwks;

    @BeforeAll
    static void startJwks() throws Exception {
        trustedKey = new RSAKeyGenerator(2048).keyID(KEY_ID).generate();
        otherKey = new RSAKeyGenerator(2048).keyID(KEY_ID).generate();
        var body = new JWKSet(trustedKey.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
        jwks = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        jwks.createContext("/jwks", exchange -> {
            try (exchange) {
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            }
        });
        jwks.start();
    }

    @AfterAll
    static void stopJwks() {
        if (jwks != null) jwks.stop(0);
    }

    @Test
    void springSecurityAcceptsTheValidControl() throws Exception {
        var authentication = provider(idToken(null)).authenticate(callback());
        assertEquals("synthetic-user", authentication.getName());
    }

    @ParameterizedTest
    @EnumSource(InvalidClaim.class)
    void springSecurityRejectsInvalidIdToken(InvalidClaim invalid) throws Exception {
        // Keep the real Spring Security provider and decoder. Only the IdP's token response is a fixture.
        var provider = provider(idToken(invalid));
        var failure = assertThrows(OAuth2AuthenticationException.class, () -> provider.authenticate(callback()));
        assertEquals(invalid == InvalidClaim.NONCE ? "invalid_nonce" : "invalid_id_token",
                failure.getError().getErrorCode());
    }

    private OidcAuthorizationCodeAuthenticationProvider provider(String token) {
        var response = OAuth2AccessTokenResponse.withToken("synthetic-access")
                .tokenType(OAuth2AccessToken.TokenType.BEARER)
                .scopes(Set.of("openid"))
                .expiresIn(120)
                .additionalParameters(Map.of("id_token", token))
                .build();
        return new OidcAuthorizationCodeAuthenticationProvider(request -> response,
                request -> new DefaultOidcUser(List.of(), request.getIdToken()));
    }

    private OAuth2LoginAuthenticationToken callback() {
        var registration = ClientRegistration.withRegistrationId("commerce")
                .clientId(CLIENT).clientSecret("fixture-secret")
                .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .authorizationUri(ISSUER + "/authorize").tokenUri(ISSUER + "/token")
                .jwkSetUri("http://127.0.0.1:" + jwks.getAddress().getPort() + "/jwks")
                .issuerUri(ISSUER).scope("openid").redirectUri(CALLBACK).build();
        var request = OAuth2AuthorizationRequest.authorizationCode()
                .clientId(CLIENT).authorizationUri(ISSUER + "/authorize").redirectUri(CALLBACK)
                .scopes(Set.of("openid")).state("synthetic-state")
                .attributes(attributes -> attributes.put("nonce", NONCE)).build();
        var response = OAuth2AuthorizationResponse.success("synthetic-code")
                .redirectUri(CALLBACK).state(request.getState()).build();
        return new OAuth2LoginAuthenticationToken(registration,
                new OAuth2AuthorizationExchange(request, response));
    }

    private String idToken(InvalidClaim invalid) throws Exception {
        var now = Instant.now();
        var claims = new JWTClaimsSet.Builder()
                .issuer(invalid == InvalidClaim.ISSUER ? "https://other.example.test" : ISSUER)
                .audience(invalid == InvalidClaim.AUDIENCE ? "other-client" : CLIENT)
                .subject("synthetic-user")
                .issueTime(Date.from(now.minusSeconds(5)))
                .expirationTime(Date.from(now.plusSeconds(120)))
                .claim("nonce", invalid == InvalidClaim.NONCE ? "other-nonce" : expectedNonce())
                .build();
        return sign(claims, invalid == InvalidClaim.SIGNATURE ? otherKey : trustedKey);
    }

    private String expectedNonce() throws Exception {
        var hash = MessageDigest.getInstance("SHA-256").digest(NONCE.getBytes(StandardCharsets.US_ASCII));
        return Base64.getUrlEncoder().withoutPadding().encodeToString(hash);
    }

    private String sign(JWTClaimsSet claims, RSAKey key) throws JOSEException {
        var jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(KEY_ID).build(), claims);
        jwt.sign(new RSASSASigner(key));
        return jwt.serialize();
    }

    private enum InvalidClaim {
        SIGNATURE, ISSUER, AUDIENCE, NONCE
    }
}
