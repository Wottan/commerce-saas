package com.commercesaas.operational;

import java.security.Principal;
import java.util.UUID;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import static com.commercesaas.operational.OperationalModels.*;

@RestController
@RequestMapping("/api/tenants/{tenantId}/stores/{storeId}")
class OperationalController {
    private final OperationalService service;
    private final ObjectReader json;

    OperationalController(OperationalService service, ObjectMapper mapper) {
        this.service = service;
        this.json = mapper.reader().with(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
                .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    }

    @GetMapping("/operational-access")
    ResponseEntity<Access> access(Principal principal, @PathVariable String tenantId, @PathVariable String storeId) {
        return ok(service.access(scope(principal, tenantId, storeId)));
    }

    @GetMapping("/operational-assignments")
    ResponseEntity<Page<ActiveAssignment>> assignments(Principal principal, @PathVariable String tenantId,
                                                        @PathVariable String storeId,
                                                        @RequestParam(required = false) String after,
                                                        @RequestParam(required = false) String limit) {
        return ok(service.assignments(scope(principal, tenantId, storeId),
                OperationalInputs.assignmentPosition(after), OperationalInputs.limit(limit)));
    }

    @GetMapping("/operational-assignments/{userId}")
    ResponseEntity<Assignment> assignment(Principal principal, @PathVariable String tenantId,
                                          @PathVariable String storeId, @PathVariable String userId) {
        AssignmentView view = service.assignment(scope(principal, tenantId, storeId), OperationalInputs.id(userId));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).eTag(view.etag()).body(view.body());
    }

    @PutMapping("/operational-assignments/{userId}")
    ResponseEntity<Void> change(Principal principal, @PathVariable String tenantId,
                                @PathVariable String storeId, @PathVariable String userId,
                                HttpServletRequest request) {
        service.change(scope(principal, tenantId, storeId), OperationalInputs.id(userId),
                OperationalInputs.ifMatch(request), OperationalInputs.command(request, json));
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @GetMapping("/operational-audit")
    ResponseEntity<Page<AuditEvent>> audit(Principal principal, @PathVariable String tenantId,
                                           @PathVariable String storeId,
                                           @RequestParam(required = false) String after,
                                           @RequestParam(required = false) String limit) {
        return ok(service.audit(scope(principal, tenantId, storeId),
                OperationalInputs.auditPosition(after), OperationalInputs.limit(limit)));
    }

    private static Scope scope(Principal principal, String tenantId, String storeId) {
        return new Scope(UUID.fromString(principal.getName()), OperationalInputs.id(tenantId), OperationalInputs.id(storeId));
    }

    private static <T> ResponseEntity<T> ok(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}