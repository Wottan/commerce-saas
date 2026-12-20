package com.commercesaas.pos;

import java.io.IOException;
import java.net.URI;
import java.security.Principal;
import java.util.Collections;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import com.commercesaas.identity.api.BrowserSession;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/tenants/{tenantId}/stores/{storeId}")
class PosController {
    private static final String TERMINALS = "/pos-terminals";
    private static final String TERMINAL = TERMINALS + "/{terminalId}";
    private final PosService service;

    PosController(PosService service) {
        this.service = service;
    }

    @GetMapping(TERMINALS)
    ResponseEntity<JsonNode> list(@PathVariable String tenantId, @PathVariable String storeId,
            @RequestParam(required = false) String limit, @RequestParam(required = false) String after,
            Principal actor, HttpServletRequest request) {
        return page(tenantId, storeId, actor, request, "LIST", null, limit, after);
    }

    @GetMapping(TERMINAL + "/history")
    ResponseEntity<JsonNode> history(@PathVariable String tenantId, @PathVariable String storeId,
            @PathVariable String terminalId, @RequestParam(required = false) String limit,
            @RequestParam(required = false) String after, Principal actor, HttpServletRequest request) {
        return page(tenantId, storeId, actor, request, "HISTORY", PosInput.id(terminalId), limit, after);
    }

    @GetMapping("/pos-terminal-audit")
    ResponseEntity<JsonNode> audit(@PathVariable String tenantId, @PathVariable String storeId,
            @RequestParam(required = false) String limit, @RequestParam(required = false) String after,
            Principal actor, HttpServletRequest request) {
        return page(tenantId, storeId, actor, request, "AUDIT", null, limit, after);
    }

    private ResponseEntity<JsonNode> page(String tenantId, String storeId, Principal actor, HttpServletRequest request,
            String operation, String terminal, String limit, String after) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(service.page(scope(tenantId, storeId, actor, request), operation, terminal, limit, after));
    }

    @GetMapping(TERMINAL)
    void detail(@PathVariable String tenantId, @PathVariable String storeId, @PathVariable String terminalId,
            Principal actor, HttpServletRequest request, HttpServletResponse response) throws IOException {
        var result = service.detail(scope(tenantId, storeId, actor, request), PosInput.id(terminalId),
                header(request, HttpHeaders.IF_MATCH), header(request, HttpHeaders.IF_NONE_MATCH));
        response.setHeader(HttpHeaders.ETAG, result.tag());
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        if (result.notModified()) {
            response.setStatus(304);
            return;
        }
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setContentLength(result.body().length);
        response.getOutputStream().write(result.body());
    }

    @PostMapping("/pos-terminal-challenges")
    ResponseEntity<JsonNode> challenge(@PathVariable String tenantId, @PathVariable String storeId,
            Principal actor, HttpServletRequest request) {
        var response = service.issue(scope(tenantId, storeId, actor, request), request,
                header(request, HttpHeaders.IF_MATCH));
        return ResponseEntity.status(201).cacheControl(CacheControl.noStore()).body(response);
    }

    @PostMapping(TERMINALS)
    ResponseEntity<JsonNode> enroll(@PathVariable String tenantId, @PathVariable String storeId,
            Principal actor, HttpServletRequest request) {
        var scope = scope(tenantId, storeId, actor, request);
        var result = service.enroll(scope, request);
        if (result.required("status").intValue() == 201) {
            var location = URI.create("/api/tenants/" + scope.tenant() + "/stores/" + scope.store()
                    + TERMINALS + "/" + result.required("id").textValue());
            return ResponseEntity.created(location).cacheControl(CacheControl.noStore())
                    .body(result.required("terminal"));
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(PosCrypto.object().set("id", result.required("id")));
    }

    @PatchMapping(TERMINAL)
    ResponseEntity<Void> change(@PathVariable String tenantId, @PathVariable String storeId,
            @PathVariable String terminalId, Principal actor, HttpServletRequest request) {
        service.change(scope(tenantId, storeId, actor, request), PosInput.id(terminalId), request,
                header(request, HttpHeaders.IF_MATCH));
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @PostMapping(TERMINAL + "/eligibility")
    ResponseEntity<Void> eligibility(@PathVariable String tenantId, @PathVariable String storeId,
            @PathVariable String terminalId, Principal actor, HttpServletRequest request) {
        service.check(scope(tenantId, storeId, actor, request), PosInput.id(terminalId), request);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    private static PosService.Scope scope(String tenantId, String storeId, Principal actor,
            HttpServletRequest request) {
        var session = request.getSession(false);
        if (actor == null || session == null || BrowserSession.expiresAt(session) == null) {
            throw new PosProblem(401, "SESSION_REQUIRED");
        }
        return new PosService.Scope(actor.getName(), PosInput.id(tenantId), PosInput.id(storeId),
                session.getId(), BrowserSession.expiresAt(session));
    }

    private static String header(HttpServletRequest request, String name) {
        var values = Collections.list(request.getHeaders(name));
        return values.isEmpty() ? null : String.join(",", values);
    }
}
