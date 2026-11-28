package com.commercesaas.tenancy;

import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonInclude;

final class TenancyModels {
    private TenancyModels() {
    }

    enum Role { ADMIN, MEMBER }
    enum MembershipStatus { ACTIVE, REVOKED }

    record Tenant(UUID id, String name) {}
    record TenantContext(Tenant tenant, Role role) {}
    record Store(UUID id, String code, String name) {}
    record StoreInput(String code, String name) {}
    record Membership(UUID userId, Role role, MembershipStatus status) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record Page<T>(List<T> items, UUID nextAfter) {}
}
