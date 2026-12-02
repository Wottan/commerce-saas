package com.commercesaas.cashregister;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.util.Collections;
import java.util.UUID;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.CacheControl;
import org.springframework.http.ETag;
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

import static com.commercesaas.cashregister.CashRegisterInputs.*;
import static com.commercesaas.cashregister.CashRegisterService.Scope;

@RestController
@RequestMapping("/api/tenants/{tenantId}/stores/{storeId}")
class CashRegisterController {
    private final CashRegisterService service;
    private final ObjectReader json;

    CashRegisterController(CashRegisterService service, ObjectMapper mapper) {
        this.service = service;
        this.json = mapper.reader().with(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
                .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    }

    @GetMapping("/cash-registers")
    ResponseEntity<byte[]> list(Principal principal, @PathVariable String tenantId, @PathVariable String storeId,
                                @RequestParam(required = false) String after, @RequestParam(required = false) String limit) {
        return json(ResponseEntity.ok(), service.list(scope(principal, tenantId, storeId), registerPosition(after), limit(limit)));
    }

    @GetMapping("/cash-registers/{registerId}")
    void detail(Principal principal, @PathVariable String tenantId, @PathVariable String storeId,
                @PathVariable String registerId, HttpServletRequest request,
                HttpServletResponse response) throws IOException {
        var detail = service.detail(scope(principal, tenantId, storeId), id(registerId));
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        if (detail.etag() != null) {
            response.setHeader(HttpHeaders.ETAG, detail.etag());
        }
        // Evaluate HTTP preconditions only after resolving the authorized representation.
        ETag current = detail.etag() == null ? null : ETag.create(detail.etag());
        if (request.getHeader(HttpHeaders.IF_MATCH) != null && !matches(request, HttpHeaders.IF_MATCH, current, true)) {
            response.setStatus(HttpServletResponse.SC_PRECONDITION_FAILED);
            return;
        }
        if (matches(request, HttpHeaders.IF_NONE_MATCH, current, false)) {
            response.setStatus(HttpServletResponse.SC_NOT_MODIFIED);
            return;
        }
        byte[] body = bytes(detail.body());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setContentLength(body.length);
        response.getOutputStream().write(body);
    }

    @GetMapping("/cash-registers/{registerId}/history")
    ResponseEntity<byte[]> history(Principal principal, @PathVariable String tenantId, @PathVariable String storeId,
                                   @PathVariable String registerId, @RequestParam(required = false) String after,
                                   @RequestParam(required = false) String limit) {
        return json(ResponseEntity.ok(), service.history(scope(principal, tenantId, storeId), id(registerId),
                historyPosition(after), limit(limit)));
    }

    @GetMapping("/cash-register-audit")
    ResponseEntity<byte[]> audit(Principal principal, @PathVariable String tenantId, @PathVariable String storeId,
                                 @RequestParam(required = false) String after, @RequestParam(required = false) String limit) {
        return json(ResponseEntity.ok(), service.audit(scope(principal, tenantId, storeId), auditPosition(after), limit(limit)));
    }

    @PostMapping("/cash-registers")
    ResponseEntity<byte[]> create(Principal principal, @PathVariable String tenantId, @PathVariable String storeId,
                                  HttpServletRequest request) {
        Scope scope = scope(principal, tenantId, storeId);
        var created = service.create(scope, command(request, json, true));
        var response = created.created() ? ResponseEntity.created(URI.create("/api/tenants/" + scope.tenant()
                + "/stores/" + scope.store() + "/cash-registers/" + created.id())) : ResponseEntity.ok();
        return json(response, created.body());
    }

    @PatchMapping("/cash-registers/{registerId}")
    ResponseEntity<Void> change(Principal principal, @PathVariable String tenantId, @PathVariable String storeId,
                                @PathVariable String registerId, HttpServletRequest request) {
        service.change(scope(principal, tenantId, storeId), id(registerId), ifMatch(request), command(request, json, false));
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    private static Scope scope(Principal principal, String tenant, String store) {
        return new Scope(UUID.fromString(principal.getName()), id(tenant), id(store));
    }

    private static ResponseEntity<byte[]> json(ResponseEntity.BodyBuilder builder, String body) {
        return builder.cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_JSON).body(bytes(body));
    }

    private static byte[] bytes(String body) {
        return body.getBytes(StandardCharsets.UTF_8);
    }

    private static boolean matches(HttpServletRequest request, String header, ETag current, boolean strong) {
        return Collections.list(request.getHeaders(header)).stream().flatMap(value -> ETag.parse(value).stream())
                .anyMatch(candidate -> candidate.isWildcard() || current != null && candidate.compare(current, strong));
    }
}
