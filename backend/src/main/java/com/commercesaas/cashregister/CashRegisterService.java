package com.commercesaas.cashregister;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import static com.commercesaas.cashregister.CashRegisterInputs.*;

@Service
class CashRegisterService {
    record Scope(UUID actor, UUID tenant, UUID store) {}
    record Detail(String body, String etag) {}
    record Created(String body, boolean created, UUID id) {}
    private record Row(String body, String cursor) {}

    private final JdbcTemplate jdbc;

    CashRegisterService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
    public String list(Scope scope, UUID after, int limit) {
        useScope(scope);
        return page(jdbc.query("select * from commerce.list_cash_registers(?, ?, ?, ?)",
                (row, index) -> new Row(row.getString("body"), encode("cr1:" + row.getObject("cursor_id"))),
                scope.tenant(), scope.store(), after, limit), limit);
    }

    @Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
    public Detail detail(Scope scope, UUID id) {
        useScope(scope);
        return jdbc.queryForObject("select * from commerce.get_cash_register(?, ?, ?)",
                (row, index) -> new Detail(row.getString("body"), row.getString("etag")),
                scope.tenant(), scope.store(), id);
    }

    @Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
    public String history(Scope scope, UUID id, Long after, int limit) {
        useScope(scope);
        return page(jdbc.query("select * from commerce.list_cash_register_history(?, ?, ?, ?, ?)",
                (row, index) -> new Row(row.getString("body"), encode("ch1:" + row.getLong("cursor_revision"))),
                scope.tenant(), scope.store(), id, after, limit), limit);
    }

    @Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
    public String audit(Scope scope, AuditPosition after, int limit) {
        useScope(scope);
        return page(jdbc.query("select * from commerce.list_cash_register_audit(?, ?, ?, ?, ?)",
                (row, index) -> new Row(row.getString("body"), auditCursor(
                        row.getObject("cursor_time", OffsetDateTime.class), row.getObject("cursor_id", UUID.class))),
                scope.tenant(), scope.store(), after.time(), after.id(), limit), limit);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Created create(Scope scope, Input input) {
        useScope(scope);
        return jdbc.queryForObject("select * from commerce.create_cash_register(?, ?, ?, ?, ?)",
                (row, index) -> new Created(row.getString("body"), row.getBoolean("created"),
                        row.getObject("register_id", UUID.class)),
                scope.tenant(), scope.store(), input.operation(), input.value(), input.error());
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void change(Scope scope, UUID id, String etag, Input input) {
        useScope(scope);
        jdbc.query("select commerce.change_cash_register(?, ?, ?, ?, ?, ?, ?)", row -> {},
                scope.tenant(), scope.store(), id, input.operation(), input.value(), etag, input.error());
    }

    private void useScope(Scope scope) {
        jdbc.queryForObject("""
                select pg_catalog.set_config('commerce.actor_id', ?, true),
                       pg_catalog.set_config('commerce.tenant_id', ?, true),
                       pg_catalog.set_config('commerce.store_id', ?, true)
                """, (row, index) -> row.getString(1),
                scope.actor().toString(), scope.tenant().toString(), scope.store().toString());
    }

    private static String page(List<Row> rows, int limit) {
        String cursor = rows.size() > limit ? "\"" + rows.get(limit - 1).cursor() + "\"" : "null";
        String items = rows.stream().limit(limit).map(Row::body).collect(Collectors.joining(","));
        return "{\"items\":[" + items + "],\"nextCursor\":" + cursor + "}";
    }
}
