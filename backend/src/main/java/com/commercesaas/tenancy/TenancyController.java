package com.commercesaas.tenancy;

import java.net.URI;
import java.security.Principal;
import java.util.UUID;
import java.util.regex.Pattern;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.commercesaas.tenancy.TenancyModels.Membership;
import com.commercesaas.tenancy.TenancyModels.Page;
import com.commercesaas.tenancy.TenancyModels.Role;
import com.commercesaas.tenancy.TenancyModels.Store;
import com.commercesaas.tenancy.TenancyModels.StoreInput;
import com.commercesaas.tenancy.TenancyModels.Tenant;
import com.commercesaas.tenancy.TenancyModels.TenantContext;

@RestController
@RequestMapping("/api/tenants")
class TenancyController {
    private static final Pattern UUID_FORMAT = Pattern.compile(
            "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
    private static final Pattern STORE_CODE = Pattern.compile("[A-Z0-9][A-Z0-9_-]{0,31}");

    private final TenancyService service;

    TenancyController(TenancyService service) {
        this.service = service;
    }

    @GetMapping
    ResponseEntity<Page<TenantContext>> tenants(Principal principal, @RequestParam(required = false) String after,
                                               @RequestParam(required = false) String limit) {
        return ok(service.tenants(actor(principal), cursor(after), pageSize(limit)));
    }

    @GetMapping("/{tenantId}")
    ResponseEntity<Tenant> tenant(Principal principal, @PathVariable String tenantId) {
        return ok(service.context(actor(principal), id(tenantId)).tenant());
    }

    @GetMapping("/{tenantId}/context")
    ResponseEntity<TenantContext> context(Principal principal, @PathVariable String tenantId) {
        return ok(service.context(actor(principal), id(tenantId)));
    }

    @GetMapping("/{tenantId}/stores")
    ResponseEntity<Page<Store>> stores(Principal principal, @PathVariable String tenantId,
                                       @RequestParam(required = false) String after,
                                       @RequestParam(required = false) String limit) {
        return ok(service.stores(actor(principal), id(tenantId), cursor(after), pageSize(limit)));
    }

    @GetMapping("/{tenantId}/stores/{storeId}")
    ResponseEntity<Store> store(Principal principal, @PathVariable String tenantId, @PathVariable String storeId) {
        return ok(service.store(actor(principal), id(tenantId), id(storeId)));
    }

    @PostMapping("/{tenantId}/stores")
    ResponseEntity<Store> createStore(Principal principal, @PathVariable String tenantId, @RequestBody JsonNode json) {
        UUID tenant = id(tenantId);
        Store created = service.createStore(actor(principal), tenant, storeInput(json));
        return ResponseEntity.created(URI.create("/api/tenants/" + tenant + "/stores/" + created.id()))
                .cacheControl(CacheControl.noStore()).body(created);
    }

    @PutMapping("/{tenantId}/stores/{storeId}")
    ResponseEntity<Store> replaceStore(Principal principal, @PathVariable String tenantId, @PathVariable String storeId,
                                       @RequestBody JsonNode json) {
        return ok(service.replaceStore(actor(principal), id(tenantId), id(storeId), storeInput(json)));
    }

    @GetMapping("/{tenantId}/memberships")
    ResponseEntity<Page<Membership>> memberships(Principal principal, @PathVariable String tenantId,
                                                  @RequestParam(required = false) String after,
                                                  @RequestParam(required = false) String limit) {
        return ok(service.memberships(actor(principal), id(tenantId), cursor(after), pageSize(limit)));
    }

    @PutMapping("/{tenantId}/memberships/{userId}")
    ResponseEntity<Membership> assign(Principal principal, @PathVariable String tenantId, @PathVariable String userId,
                                      @RequestBody JsonNode json) {
        return ok(service.assign(actor(principal), id(tenantId), id(userId), roleInput(json)));
    }

    @DeleteMapping("/{tenantId}/memberships/{userId}")
    ResponseEntity<Void> revoke(Principal principal, @PathVariable String tenantId, @PathVariable String userId) {
        service.revoke(actor(principal), id(tenantId), id(userId));
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    private static UUID actor(Principal principal) {
        return UUID.fromString(principal.getName());
    }

    private static UUID id(String value) {
        if (!UUID_FORMAT.matcher(value).matches()) {
            throw TenancyFailure.badRequest();
        }
        return UUID.fromString(value);
    }

    private static UUID cursor(String value) {
        return value == null ? null : id(value);
    }

    private static int pageSize(String value) {
        if (value == null) {
            return 25;
        }
        try {
            int limit = Integer.parseInt(value);
            if (limit >= 1 && limit <= 100) {
                return limit;
            }
        } catch (NumberFormatException ignored) {
            // Invalid page sizes have a uniform contract response.
        }
        throw TenancyFailure.badRequest();
    }

    private static StoreInput storeInput(JsonNode json) {
        if (!json.isObject() || json.size() != 2 || !json.path("code").isTextual() || !json.path("name").isTextual()) {
            throw TenancyFailure.badRequest();
        }
        String code = json.get("code").textValue();
        String name = json.get("name").textValue().strip();
        if (!STORE_CODE.matcher(code).matches() || name.isEmpty() || name.codePointCount(0, name.length()) > 120
                || name.indexOf(0) >= 0) {
            throw TenancyFailure.badRequest();
        }
        return new StoreInput(code, name);
    }

    private static Role roleInput(JsonNode json) {
        if (!json.isObject() || json.size() != 1 || !json.path("role").isTextual()) {
            throw TenancyFailure.badRequest();
        }
        try {
            return Role.valueOf(json.get("role").textValue());
        } catch (IllegalArgumentException failure) {
            throw TenancyFailure.badRequest();
        }
    }

    private static <T> ResponseEntity<T> ok(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}
