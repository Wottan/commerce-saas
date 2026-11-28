package com.commercesaas.identity.api;

import java.io.IOException;

import jakarta.servlet.http.HttpServletResponse;

final class AuthResponses {
    private AuthResponses() {
    }

    static void error(HttpServletResponse response, int status, String code) throws IOException {
        response.setHeader("Cache-Control", "no-store");
        response.setStatus(status);
        response.setContentType("application/json");
        response.getWriter().write("{\"code\":\"" + code + "\"}");
    }

    static void redirect(HttpServletResponse response, String location) {
        response.setHeader("Cache-Control", "no-store");
        response.setHeader("Referrer-Policy", "no-referrer");
        response.setStatus(HttpServletResponse.SC_FOUND);
        response.setHeader("Location", location);
    }
}
