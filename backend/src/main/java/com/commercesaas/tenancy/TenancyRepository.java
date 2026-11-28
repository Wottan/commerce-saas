package com.commercesaas.tenancy;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import static com.commercesaas.tenancy.TenancyModels.*;

@Repository
class TenancyRepository {
    private static final RowMapper<TenantContext> TENANT = (rs, row) -> new TenantContext(
            new Tenant(rs.getObject("tenant_id", UUID.class), rs.getString("name")),
            Role.valueOf(rs.getString("role")));
    private static final RowMapper<Store> STORE = (rs, row) -> new Store(
            rs.getObject("id", UUID.class), rs.getString("code"), rs.getString("name"));
    private static final RowMapper<Membership> MEMBERSHIP = (rs, row) -> new Membership(
            rs.getObject("user_id", UUID.class), Role.valueOf(rs.getString("role")),
            MembershipStatus.valueOf(rs.getString("status")));

    private final JdbcTemplate jdbc;

    TenancyRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    void begin(UUID actor) {
        jdbc.queryForObject("""
                select pg_catalog.set_config('commerce.tenant_id', '', true),
                       pg_catalog.set_config('commerce.actor_id', ?, true)
                """, (rs, row) -> rs.getString(2), actor.toString());
    }

    void scope(UUID tenant) {
        jdbc.queryForObject("select pg_catalog.set_config('commerce.tenant_id', ?, true)", String.class,
                tenant.toString());
    }

    List<TenantContext> tenants(UUID after, int limit) {
        return jdbc.query("select * from commerce.list_my_tenants(?, ?) order by tenant_id",
                TENANT, after, limit);
    }

    Optional<TenantContext> resolve(UUID tenant) {
        return jdbc.query("select * from commerce.resolve_tenant(?)", TENANT, tenant).stream().findFirst();
    }

    void lock(UUID tenant) {
        jdbc.query("select commerce.lock_tenant(?)", rs -> {}, tenant);
    }

    List<Store> stores(UUID tenant, UUID after, int limit) {
        return jdbc.query("""
                select id, code, name from commerce.store
                where tenant_id = ? and (cast(? as uuid) is null or id > ?)
                order by id limit ?
                """, STORE, tenant, after, after, limit);
    }

    Optional<Store> store(UUID tenant, UUID id) {
        return jdbc.query("select id, code, name from commerce.store where tenant_id = ? and id = ?",
                STORE, tenant, id).stream().findFirst();
    }

    Store createStore(UUID tenant, StoreInput input) {
        UUID id = UUID.randomUUID();
        jdbc.update("insert into commerce.store(tenant_id, id, code, name) values (?, ?, ?, ?)",
                tenant, id, input.code(), input.name());
        return new Store(id, input.code(), input.name());
    }

    Store replaceStore(UUID tenant, UUID id, StoreInput input) {
        int changed = jdbc.update("""
                update commerce.store set code = ?, name = ?, updated_at = statement_timestamp()
                where tenant_id = ? and id = ?
                """, input.code(), input.name(), tenant, id);
        if (changed == 0) {
            throw TenancyFailure.notFound();
        }
        return new Store(id, input.code(), input.name());
    }

    List<Membership> memberships(UUID tenant, UUID after, int limit) {
        return jdbc.query("""
                select user_id, role, status from commerce.tenant_membership
                where tenant_id = ? and (cast(? as uuid) is null or user_id > ?)
                order by user_id limit ?
                """, MEMBERSHIP, tenant, after, after, limit);
    }

    void assign(UUID tenant, UUID user, Role role) {
        jdbc.query("select commerce.assign_membership(?, ?, ?)", rs -> {}, tenant, user, role.name());
    }

    void revoke(UUID tenant, UUID user) {
        jdbc.query("select commerce.revoke_membership(?, ?)", rs -> {}, tenant, user);
    }
}
