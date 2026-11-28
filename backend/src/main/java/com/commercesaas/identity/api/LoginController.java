package com.commercesaas.identity.api;

import java.io.IOException;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class LoginController {
    private final OidcFlow oidc;

    LoginController(OidcFlow oidc) {
        this.oidc = oidc;
    }

    @GetMapping("/auth/login")
    void login(HttpServletRequest request, HttpServletResponse response) throws IOException {
        oidc.start(request, response);
    }

    @GetMapping(OidcSettings.CALLBACK)
    void fallback(HttpServletRequest request, HttpServletResponse response) {
        oidc.fail(request, response);
    }
}
