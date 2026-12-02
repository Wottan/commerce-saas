package com.commercesaas.operational;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import static com.commercesaas.operational.OperationalModels.*;

@Repository
class OperationalRepository {
    private static final RowMapper<ActiveAssignment> ACTIVE = (row, index) ->
            new ActiveAssignment(row.getObject("user_id", UUID.class), row.getString("role"));
    private static final RowMapper<AuditEvent> AUDIT = (row, index) ->
            new AuditEvent(row.getObject("id", UUID.class), row.getObject("occurred_at", OffsetDateTime.class),
                    row.getString("actor_kind"), row.getObject("actor_user_id", UUID.class),
                    row.getObject("target_user_id", UUID.class), row.getString("action"),
                    row.getString("reason"), row.getString("result"), row.getString("previous_role"),
                    row.getString("new_role"));

    private final JdbcTemplate jdbc;

    OperationalRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    void useScope(Scope scope) {
        jdbc.queryForObject("""
                select pg_catalog.set_config('commerce.actor_id', ?, true),
                       pg_catalog.set_config('commerce.tenant_id', ?, true),
                       pg_catalog.set_config('commerce.store_id', ?, true)
                """, (row, index) -> row.getString(1),
                scope.actor().toString(), scope.tenant().toString(), scope.store().toString());
    }

    String effectiveRole(Scope scope) {
        return jdbc.queryForObject("select commerce.get_operational_access(?, ?)", String.class,
                scope.tenant(), scope.store());
    }

    AssignmentView assignment(Scope scope, UUID target) {
        return jdbc.queryForObject("select * from commerce.get_operational_assignment(?, ?, ?)",
                (row, index) -> new AssignmentView(
                        new Assignment(target, row.getString("state"), row.getString("role")), row.getString("etag")),
                scope.tenant(), scope.store(), target);
    }

    void change(Scope scope, UUID target, String etag, Command command) {
        jdbc.query("select commerce.change_operational_assignment(?, ?, ?, ?, ?, ?, ?)", row -> {},
                scope.tenant(), scope.store(), target, etag, command.action(), command.role(), command.reason());
    }

    List<ActiveAssignment> assignments(Scope scope, UUID after, int limit) {
        return jdbc.query("""
                select * from commerce.list_operational_assignments(?, ?, ?, ?) order by user_id
                """, ACTIVE, scope.tenant(), scope.store(), after, limit);
    }

    List<AuditEvent> audit(Scope scope, AuditPosition after, int limit) {
        return jdbc.query("""
                select * from commerce.list_operational_audit(?, ?, ?, ?, ?) order by occurred_at desc, id desc
                """, AUDIT, scope.tenant(), scope.store(), after.time(), after.id(), limit);
    }
}