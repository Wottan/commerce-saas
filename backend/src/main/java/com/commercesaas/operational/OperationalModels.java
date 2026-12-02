package com.commercesaas.operational;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

final class OperationalModels {
    private OperationalModels() {}

    record Scope(UUID actor, UUID tenant, UUID store) {}
    record Access(UUID storeId, String effectiveRole) {}
    record Assignment(UUID userId, String state, String role) {}
    record AssignmentView(Assignment body, String etag) {}
    record ActiveAssignment(UUID userId, String role) {}
    record Command(String action, String role, String reason) {
        static final Command INVALID = new Command(null, null, null);
    }
    record AuditEvent(UUID id, OffsetDateTime occurredAt, String actorKind, UUID actorUserId,
                      UUID targetUserId, String action, String reason, String result,
                      String previousRole, String newRole) {}
    record AuditPosition(OffsetDateTime time, UUID id) {}
    record Page<T>(List<T> items, String nextCursor) {}
}