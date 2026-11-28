package com.commercesaas.identity.api;

import java.net.URI;

record OidcSettings(String issuer, String clientId, String clientSecret, String origin) {
    static final String CALLBACK = "/login/oauth2/code/commerce";

    OidcSettings {
        if (issuer.isBlank()) {
            if (!clientId.isBlank() || !clientSecret.isBlank() || !origin.isBlank()) {
                throw new IllegalArgumentException("Configure all OIDC settings together");
            }
        } else {
            var issuerUri = httpsUri(issuer);
            var originUri = httpsUri(origin);
            if (issuerUri == null || originUri == null || clientId.isBlank() || clientSecret.isBlank()
                    || !originUri.getRawPath().isEmpty() || originUri.getPort() == 443) {
                throw new IllegalArgumentException("OIDC requires a confidential client and HTTPS issuer and origin");
            }
        }
    }

    boolean enabled() {
        return !issuer.isBlank();
    }

    private static URI httpsUri(String raw) {
        try {
            URI uri = URI.create(raw);
            return "https".equals(uri.getScheme()) && uri.getHost() != null && uri.getRawUserInfo() == null
                    && uri.getRawQuery() == null && uri.getRawFragment() == null ? uri : null;
        } catch (IllegalArgumentException malformed) {
            return null;
        }
    }
}
