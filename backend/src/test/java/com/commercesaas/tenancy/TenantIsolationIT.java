package com.commercesaas.tenancy;

import java.util.UUID;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import com.commercesaas.testing.DatabaseRoles;
import com.github.dockerjava.api.model.ExposedPort;
import com.github.dockerjava.api.model.PortBinding;
import com.github.dockerjava.api.model.Ports;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
class TenantIsolationIT {
    @Container
    static final PostgreSQLContainer<?> POSTGRES = DatabaseRoles.configure(new PostgreSQLContainer<>(
            DockerImageName.parse(System.getProperty("postgres.test.image", "postgres:16-alpine"))
                    .asCompatibleSubstituteFor("postgres"))
            .withCreateContainerCmdModifier(command -> command.getHostConfig().withPortBindings(
                    new PortBinding(Ports.Binding.bindIpAndPort("127.0.0.1", 0), ExposedPort.tcp(5432)))));
    private static HikariDataSource pool;
    private static JdbcTemplate runtime;
    private static JdbcTemplate operator;
    private static JdbcTemplate inspector;
    private static TransactionTemplate transaction;

    @BeforeAll
    static void configure() throws Exception {
        var admin = DatabaseRoles.datasource(POSTGRES, POSTGRES.getUsername(), POSTGRES.getPassword());
        // Exercise adoption of a database previously installed with the US-002 configuration.
        Flyway.configure().dataSource(admin).target("3").load().migrate();
        inspector = new JdbcTemplate(admin);
        UUID existing = inspector.queryForObject("SELECT commerce.provision_global_user(?, ?)", UUID.class,
                "https://example.test", "preexisting");
        String session = UUID.randomUUID().toString();
        long now = System.currentTimeMillis();
        inspector.update("""
                INSERT INTO commerce.spring_session
                    (primary_id, session_id, creation_time, last_access_time, max_inactive_interval,
                     expiry_time, principal_name)
                VALUES (?, ?, ?, ?, 1800, ?, ?)
                """, session, session, now, now, now + 1_800_000, existing.toString());
        inspector.update("""
                INSERT INTO commerce.spring_session_attributes (session_primary_id, attribute_name, attribute_bytes)
                VALUES (?, 'preexisting', decode('1234', 'hex'))
                """, session);
        DatabaseRoles.provision(POSTGRES);
        var migrator = DatabaseRoles.datasource(POSTGRES, DatabaseRoles.MIGRATOR, DatabaseRoles.MIGRATOR_PASSWORD);
        assertEquals(2, Flyway.configure().dataSource(migrator).target("5").load().migrate().migrationsExecuted);
        var config = new HikariConfig();
        config.setJdbcUrl(POSTGRES.getJdbcUrl());
        config.setUsername(DatabaseRoles.RUNTIME);
        config.setPassword(DatabaseRoles.RUNTIME_PASSWORD);
        config.setMaximumPoolSize(1);
        pool = new HikariDataSource(config);
        runtime = new JdbcTemplate(pool);
        transaction = new TransactionTemplate(new DataSourceTransactionManager(pool));
        operator = new JdbcTemplate(DatabaseRoles.datasource(POSTGRES, DatabaseRoles.OPERATOR,
                DatabaseRoles.OPERATOR_PASSWORD));

        UUID legacyMember = user();
        UUID legacyTenant = tenant(existing);
        UUID legacySibling = tenant(legacyMember);
        UUID legacyStore = operationalStore(legacyTenant, existing);
        UUID legacyOtherStore = operationalStore(legacySibling, legacyMember);
        assign(transaction, runtime, legacyTenant, existing, legacyMember, "MEMBER");
        assign(transaction, runtime, legacySibling, legacyMember, existing, "MEMBER");
        var before = v5Snapshot(legacyTenant, legacySibling);
        assertEquals(List.of(2, 2, 4, 6), before.stream().map(List::size).toList());

        var flyway = Flyway.configure().dataSource(migrator).load();
        assertEquals(1, flyway.migrate().migrationsExecuted);
        assertEquals(0, flyway.migrate().migrationsExecuted);
        assertEquals(before, v5Snapshot(legacyTenant, legacySibling));
        assertEquals("ADMIN", operationalRole(legacyTenant, legacyStore, existing));
        assertEquals("ADMIN", operationalRole(legacySibling, legacyOtherStore, legacyMember));
        assertSqlState("P2001", () -> operationalRole(legacyTenant, legacyStore, legacyMember));
        assertEquals(0L, inspector.queryForObject("SELECT count(*) FROM commerce.store_operational_assignment", Long.class));
        assertEquals(0L, inspector.queryForObject("SELECT count(*) FROM commerce.store_operational_audit", Long.class));
        assertEquals(List.of(1L, 1L), inspector.queryForList("""
                SELECT access_epoch FROM commerce.global_user WHERE id IN (?, ?) ORDER BY id
                """, Long.class, existing, legacyMember));
        assertEquals(List.of(1L, 1L, 1L, 1L), inspector.queryForList("""
                SELECT access_epoch FROM commerce.tenant_membership WHERE tenant_id IN (?, ?) ORDER BY tenant_id, user_id
                """, Long.class, legacyTenant, legacySibling));
        assertEquals(existing, runtime.queryForObject(
                "SELECT user_id FROM commerce.external_identity WHERE subject = 'preexisting'", UUID.class));
        assertEquals(existing.toString(), runtime.queryForObject(
                "SELECT principal_name FROM commerce.spring_session WHERE session_id = ?", String.class, session));
        assertArrayEquals(new byte[] {0x12, 0x34}, runtime.queryForObject("""
                SELECT attribute_bytes FROM commerce.spring_session_attributes
                WHERE session_primary_id = ? AND attribute_name = 'preexisting'
                """, byte[].class, session));
    }

    private static List<List<Map<String, Object>>> v5Snapshot(UUID first, UUID second) {
        return List.of(
                inspector.queryForList("SELECT * FROM commerce.tenant WHERE id IN (?, ?) ORDER BY id", first, second),
                inspector.queryForList("SELECT * FROM commerce.store WHERE tenant_id IN (?, ?) ORDER BY tenant_id, id", first, second),
                inspector.queryForList("""
                        SELECT tenant_id, user_id, role, status, created_at, updated_at FROM commerce.tenant_membership
                        WHERE tenant_id IN (?, ?) ORDER BY tenant_id, user_id
                        """, first, second),
                inspector.queryForList("""
                        SELECT * FROM commerce.tenant_access_audit WHERE tenant_id IN (?, ?) ORDER BY id
                        """, first, second));
    }

    @AfterAll
    static void closePool() {
        if (pool != null) pool.close();
    }

    @Test
    void provisioningIsAtomicAndUsesTheSeparateOperator() {
        UUID user = user();
        UUID tenant = tenant(user);
        assertEquals(1L, inspector.queryForObject("""
                SELECT count(*) FROM commerce.tenant_membership
                WHERE tenant_id = ? AND user_id = ? AND role = 'ADMIN' AND status = 'ACTIVE'
                """, Long.class, tenant, user));
        assertEquals(1L, inspector.queryForObject(
                "SELECT count(*) FROM commerce.tenant_access_audit WHERE tenant_id = ?", Long.class, tenant));
        assertEquals(1L, operator.queryForObject("""
                SELECT count(*) FROM commerce.tenant_access_audit
                WHERE tenant_id = ? AND action = 'PROVISIONED' AND operator_name = SESSION_USER
                """, Long.class, tenant));
        String invalidName = UUID.randomUUID().toString();
        assertThrows(DataAccessException.class, () -> operator.queryForObject(
                "SELECT commerce.provision_tenant(?, ?)", UUID.class, invalidName, UUID.randomUUID()));
        assertEquals(0L, inspector.queryForObject(
                "SELECT count(*) FROM commerce.tenant WHERE name = ?", Long.class, invalidName));
        UUID suspended = user();
        operator.queryForObject("SELECT commerce.suspend_global_user(?)", Boolean.class, suspended);
        assertThrows(DataAccessException.class, () -> operator.queryForObject(
                "SELECT commerce.provision_tenant(?, ?)", UUID.class, invalidName, suspended));
        assertEquals(0L, inspector.queryForObject(
                "SELECT count(*) FROM commerce.tenant WHERE name = ?", Long.class, invalidName));
        assertThrows(DataAccessException.class, () -> runtime.queryForObject(
                "SELECT commerce.provision_tenant(?, ?)", UUID.class, invalidName, user));
        UUID blocked = user();
        inspector.execute("""
                ALTER TABLE commerce.tenant_access_audit ADD CONSTRAINT test_reject_audit
                CHECK (target_user_id <> '%s'::uuid)
                """.formatted(blocked));
        try {
            assertThrows(DataAccessException.class, () -> operator.queryForObject(
                    "SELECT commerce.provision_tenant(?, ?)", UUID.class, invalidName, blocked));
            assertEquals(0L, inspector.queryForObject(
                    "SELECT count(*) FROM commerce.tenant WHERE name = ?", Long.class, invalidName));
            assertEquals(0L, inspector.queryForObject(
                    "SELECT count(*) FROM commerce.tenant_membership WHERE user_id = ?", Long.class, blocked));
            assertEquals(0L, inspector.queryForObject(
                    "SELECT count(*) FROM commerce.tenant_access_audit WHERE target_user_id = ?", Long.class, blocked));
        } finally {
            inspector.execute("ALTER TABLE commerce.tenant_access_audit DROP CONSTRAINT test_reject_audit");
        }
    }

    @Test
    void runtimePoolRemovesContextAfterCommitAndRollback() {
        UUID user = user();
        UUID a = tenant(user);
        UUID b = tenant(user);
        UUID store = UUID.randomUUID();
        Integer pid = runtime.queryForObject("SELECT pg_backend_pid()", Integer.class);
        assertEquals(DatabaseRoles.RUNTIME, runtime.queryForObject("SELECT current_user", String.class));
        assertFalse(runtime.queryForObject("""
                SELECT rolsuper OR rolbypassrls OR rolcreaterole FROM pg_roles WHERE rolname = current_user
                """, Boolean.class));
        assertFalse(runtime.queryForObject("SELECT has_schema_privilege(current_user, 'commerce', 'CREATE')",
                Boolean.class));
        assertFalse(runtime.queryForObject("SELECT has_table_privilege(current_user, 'commerce.store', 'TRUNCATE')",
                Boolean.class));
        assertFalse(runtime.queryForObject("""
                SELECT pg_has_role(current_user, 'commerce_migrator', 'MEMBER')
                    OR pg_has_role(current_user, 'commerce_operator', 'MEMBER')
                    OR pg_has_role(current_user, 'commerce_tenant_discovery', 'MEMBER')
                    OR pg_has_role(current_user, 'commerce_tenant_mutator', 'MEMBER')
                """, Boolean.class));
        assertThrows(DataAccessException.class, () -> runtime.update(
                "UPDATE commerce.tenant_membership SET role = 'ADMIN'"));

        transaction.executeWithoutResult(status -> {
            context(runtime, user, a);
            runtime.update("INSERT INTO commerce.store(tenant_id, id, code, name) VALUES (?, ?, 'ONE', 'One')",
                    a, store);
            assertEquals(1L, countAllStores());
        });
        assertEquals(0L, countAllStores());
        assertThrows(DataAccessException.class, () -> transaction.executeWithoutResult(status -> {
            context(runtime, user, a);
            runtime.update("INSERT INTO commerce.store(tenant_id, id, code, name) VALUES (?, ?, 'CROSS', 'Cross')",
                    b, UUID.randomUUID());
        }));
        assertThrows(DataAccessException.class, () -> inspector.update("""
                INSERT INTO commerce.tenant_access_audit(tenant_id, actor_user_id, store_id, action)
                VALUES (?, ?, ?, 'STORE_CREATED')
                """, b, user, store));
        transaction.executeWithoutResult(status -> {
            context(runtime, user, b);
            assertEquals(0L, countAllStores());
            status.setRollbackOnly();
        });
        assertEquals(pid, runtime.queryForObject("SELECT pg_backend_pid()", Integer.class));
        assertEquals(0L, countAllStores());
        transaction.executeWithoutResult(status -> {
            runtime.queryForObject("SELECT set_config('commerce.tenant_id', 'invalid', true)", String.class);
            assertEquals(0L, countAllStores());
        });
    }

    @Test
    void committedRevocationStopsAnAlreadyWaitingStoreWriteAndKeepsOtherTenantAccess() throws Exception {
        UUID admin = user();
        UUID other = user();
        UUID a = tenant(admin);
        UUID b = tenant(other);
        assign(transaction, runtime, a, admin, other, "ADMIN");
        var ds = DatabaseRoles.datasource(POSTGRES, DatabaseRoles.RUNTIME, DatabaseRoles.RUNTIME_PASSWORD);
        var jdbc = new JdbcTemplate(ds);
        var tx = new TransactionTemplate(new DataSourceTransactionManager(ds));
        var service = new TenancyService(new TenancyRepository(jdbc));
        var waiter = new java.util.concurrent.CompletableFuture<Integer>();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var writing = transaction.execute(status -> {
                context(runtime, admin, a);
                runtime.queryForList("SELECT commerce.lock_tenant(?)", a);
                var attempt = executor.submit(() -> tx.executeWithoutResult(ignored -> {
                    waiter.complete(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
                    service.createStore(other, a, new TenancyModels.StoreInput("WAIT", "Waiting store"));
                }));
                awaitLock(waiter);
                runtime.queryForList("SELECT commerce.revoke_membership(?, ?)", a, other);
                return attempt;
            });
            var failure = assertThrows(java.util.concurrent.ExecutionException.class,
                    () -> writing.get(15, TimeUnit.SECONDS));
            assertInstanceOf(TenancyFailure.class, failure.getCause());
        }
        assertEquals(0L, inspector.queryForObject("SELECT count(*) FROM commerce.store WHERE tenant_id = ?", Long.class, a));
        assertEquals(TenancyModels.Role.ADMIN, tx.execute(status -> service.context(other, b)).role());
    }

    @Test
    void suspensionBeforeDemotionLeavesTheOtherAdministratorAndMemberCannotMutate() throws Exception {
        UUID admin = user();
        UUID suspended = user();
        UUID member = user();
        UUID tenant = tenant(admin);
        assign(transaction, runtime, tenant, admin, suspended, "ADMIN");
        assign(transaction, runtime, tenant, admin, member, "MEMBER");
        var forbidden = assertThrows(DataAccessException.class,
                () -> assign(transaction, runtime, tenant, member, member, "ADMIN"));
        assertEquals("P2002", ((java.sql.SQLException) forbidden.getMostSpecificCause()).getSQLState());
        var ds = DatabaseRoles.datasource(POSTGRES, DatabaseRoles.OPERATOR, DatabaseRoles.OPERATOR_PASSWORD);
        var jdbc = new JdbcTemplate(ds);
        var tx = new TransactionTemplate(new DataSourceTransactionManager(ds));
        var waiter = new java.util.concurrent.CompletableFuture<Integer>();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var writing = tx.execute(status -> {
                jdbc.queryForObject("SELECT commerce.suspend_global_user(?)", Boolean.class, suspended);
                var attempt = executor.submit(() -> transaction.executeWithoutResult(ignored -> {
                    waiter.complete(runtime.queryForObject("SELECT pg_backend_pid()", Integer.class));
                    context(runtime, admin, tenant);
                    runtime.queryForList("SELECT commerce.assign_membership(?, ?, 'MEMBER')", tenant, admin);
                }));
                awaitLock(waiter);
                return attempt;
            });
            var failure = assertThrows(java.util.concurrent.ExecutionException.class,
                    () -> writing.get(15, TimeUnit.SECONDS));
            var db = assertInstanceOf(DataAccessException.class, failure.getCause());
            assertEquals("P2003", ((java.sql.SQLException) db.getMostSpecificCause()).getSQLState());
        }
        assertEquals("ADMIN", inspector.queryForObject("""
                SELECT role FROM commerce.tenant_membership WHERE tenant_id = ? AND user_id = ?
                """, String.class, tenant, admin));
        for (UUID ineligible : new UUID[] {suspended, UUID.randomUUID()}) {
            var rejected = assertThrows(DataAccessException.class,
                    () -> assign(transaction, runtime, tenant, admin, ineligible, "MEMBER"));
            assertEquals("P2004", ((java.sql.SQLException) rejected.getMostSpecificCause()).getSQLState());
        }
    }

    private static void awaitLock(java.util.concurrent.CompletableFuture<Integer> waiter) {
        int pid = waiter.orTimeout(5, TimeUnit.SECONDS).join();
        for (int attempt = 0; attempt < 100; attempt++) {
            if (Boolean.TRUE.equals(inspector.queryForObject(
                    "SELECT EXISTS (SELECT 1 FROM pg_locks WHERE pid = ? AND NOT granted)", Boolean.class, pid))) return;
            java.util.concurrent.locks.LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(25));
        }
        fail("Concurrent PostgreSQL operation never waited on a lock");
    }

    @Test
    void concurrentSelfDemotionsPreserveOneEligibleAdministrator() throws Exception {
        UUID first = user();
        UUID second = user();
        UUID tenant = tenant(first);
        assign(transaction, runtime, tenant, first, second, "ADMIN");
        var start = new CyclicBarrier(2);
        var ds = DatabaseRoles.datasource(POSTGRES, DatabaseRoles.RUNTIME, DatabaseRoles.RUNTIME_PASSWORD);
        var jdbc = new JdbcTemplate(ds);
        var tx = new TransactionTemplate(new DataSourceTransactionManager(ds));
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var one = executor.submit(() -> demote(start, tx, jdbc, tenant, first));
            var two = executor.submit(() -> demote(start, tx, jdbc, tenant, second));
            assertNotEquals(one.get(15, TimeUnit.SECONDS), two.get(15, TimeUnit.SECONDS));
        }
        assertEquals(1L, inspector.queryForObject("""
                SELECT count(*) FROM commerce.tenant_membership
                WHERE tenant_id = ? AND role = 'ADMIN' AND status = 'ACTIVE'
                """, Long.class, tenant));
    }

    private static boolean demote(CyclicBarrier start, TransactionTemplate tx, JdbcTemplate jdbc, UUID tenant,
                                  UUID user) throws Exception {
        start.await(10, TimeUnit.SECONDS);
        try {
            assign(tx, jdbc, tenant, user, user, "MEMBER");
            return true;
        } catch (DataAccessException e) {
            assertInstanceOf(java.sql.SQLException.class, e.getMostSpecificCause());
            assertEquals("P2003", ((java.sql.SQLException) e.getMostSpecificCause()).getSQLState());
            return false;
        }
    }

    private static void assign(TransactionTemplate tx, JdbcTemplate jdbc, UUID tenant, UUID actor, UUID target,
                               String role) {
        tx.executeWithoutResult(status -> {
            context(jdbc, actor, tenant);
            jdbc.queryForList("SELECT commerce.assign_membership(?, ?, ?)", tenant, target, role);
        });
    }

    private static void context(JdbcTemplate jdbc, UUID actor, UUID tenant) {
        jdbc.queryForObject("SELECT set_config('commerce.actor_id', ?, true)", String.class, actor.toString());
        jdbc.queryForObject("SELECT set_config('commerce.tenant_id', ?, true)", String.class, tenant.toString());
    }

    @Test
    void staleGrantAndRetirementCannotUndoLaterDecisions() {
        UUID admin = user();
        UUID peer = user();
        UUID member = user();
        UUID tenant = tenant(admin);
        UUID store = operationalStore(tenant, admin);
        UUID otherStore = operationalStore(tenant, admin);
        assign(transaction, runtime, tenant, admin, peer, "ADMIN");
        assign(transaction, runtime, tenant, admin, member, "MEMBER");

        String absent = operationalEtag(tenant, store, admin, member);
        assertSqlState("P2012", () ->
                operationalChange(tenant, store, peer, member, absent, "ASSIGN", "OPERADOR_CAJA", null));
        assertSqlState("P2013", () ->
                operationalChange(tenant, store, admin, member, absent, "REVOKE", null, "ACCESS_REVIEW"));
        assertEquals(absent, operationalEtag(tenant, store, admin, member));
        operationalChange(tenant, store, admin, member, absent, "ASSIGN", "OPERADOR_CAJA", null);
        String granted = operationalEtag(tenant, store, admin, member);
        operationalChange(tenant, store, admin, member, granted, "ASSIGN", "OPERADOR_CAJA", null);
        assertEquals(granted, operationalEtag(tenant, store, admin, member));
        assertSqlState("P2012", () ->
                operationalChange(tenant, store, admin, member, absent, "ASSIGN", "OPERADOR_CAJA", null));
        assertSqlState("P2001", () -> operationalRole(tenant, otherStore, member));
        assertEquals("OPERADOR_CAJA", operationalRole(tenant, store, member));
        operationalChange(tenant, otherStore, admin, member, operationalEtag(tenant, otherStore, admin, member),
                "ASSIGN", "OPERADOR_CAJA", null);

        operationalChange(tenant, store, admin, member, granted, "REVOKE", null, "ACCESS_REVIEW");
        String revoked = operationalEtag(tenant, store, admin, member);
        operationalChange(tenant, store, admin, member, revoked, "REVOKE", null, "ACCESS_REVIEW");
        assertEquals(revoked, operationalEtag(tenant, store, admin, member));
        assertSqlState("P2012", () ->
                operationalChange(tenant, store, admin, member, granted, "ASSIGN", "OPERADOR_CAJA", null));
        assertSqlState("P2001", () -> operationalRole(tenant, store, member));
        assertEquals("OPERADOR_CAJA", operationalRole(tenant, otherStore, member));
        operationalChange(tenant, store, admin, member, revoked, "ASSIGN", "RESPONSABLE_SUCURSAL", null);
        assertSqlState("P2012", () ->
                operationalChange(tenant, store, admin, member, granted, "REVOKE", null, "ACCESS_REVIEW"));
        assertEquals("RESPONSABLE_SUCURSAL", operationalRole(tenant, store, member));
        int auditCount = transaction.execute(status -> {
            operationalContext(tenant, store, admin);
            return runtime.queryForList("""
                    SELECT * FROM commerce.list_operational_audit(?, ?, NULL, NULL, 10)
                    """, tenant, store).size();
        });
        assertEquals(3, auditCount);
    }

    @Test
    void suspensionAndRestorationInvalidateAnAbsentAssignmentCondition() {
        UUID admin = user();
        UUID member = user();
        UUID tenant = tenant(admin);
        UUID store = operationalStore(tenant, admin);
        assign(transaction, runtime, tenant, admin, member, "MEMBER");
        String absent = operationalEtag(tenant, store, admin, member);

        operator.update("UPDATE commerce.global_user SET status = 'SUSPENDED' WHERE id = ?", member);
        inspector.update("UPDATE commerce.global_user SET status = 'ACTIVE' WHERE id = ?", member);

        assertSqlState("P2012", () ->
                operationalChange(tenant, store, admin, member, absent, "ASSIGN", "OPERADOR_CAJA", null));
        String refreshed = operationalEtag(tenant, store, admin, member);
        operationalChange(tenant, store, admin, member, refreshed, "ASSIGN", "OPERADOR_CAJA", null);
        operator.update("UPDATE commerce.global_user SET status = 'SUSPENDED' WHERE id = ?", member);
        inspector.update("UPDATE commerce.global_user SET status = 'ACTIVE' WHERE id = ?", member);
        assertSqlState("P2001", () -> operationalRole(tenant, store, member));
        assertEquals("REVOKED", transaction.execute(status -> {
            operationalContext(tenant, store, admin);
            return runtime.queryForObject("SELECT state FROM commerce.get_operational_assignment(?, ?, ?)",
                    String.class, tenant, store, member);
        }));
    }

    @Test
    void twoAdministratorsWithCurrentConditionsCanConfirmOnlyOneGrant() throws Exception {
        UUID admin = user();
        UUID peer = user();
        UUID member = user();
        UUID tenant = tenant(admin);
        UUID store = operationalStore(tenant, admin);
        assign(transaction, runtime, tenant, admin, peer, "ADMIN");
        assign(transaction, runtime, tenant, admin, member, "MEMBER");
        String original = operationalEtag(tenant, store, admin, member);
        String peerOriginal = operationalEtag(tenant, store, peer, member);

        var source = DatabaseRoles.datasource(POSTGRES, DatabaseRoles.RUNTIME, DatabaseRoles.RUNTIME_PASSWORD);
        var peerJdbc = new JdbcTemplate(source);
        var peerTransaction = new TransactionTemplate(new DataSourceTransactionManager(source));
        var start = new CyclicBarrier(2);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = executor.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return grantOutcome(transaction, runtime, tenant, store, admin, member, original, "OPERADOR_CAJA");
            });
            var second = executor.submit(() -> {
                start.await(5, TimeUnit.SECONDS);
                return grantOutcome(peerTransaction, peerJdbc, tenant, store, peer, member,
                        peerOriginal, "RESPONSABLE_SUCURSAL");
            });
            assertEquals(java.util.Set.of("CONFIRMED", "P2012"),
                    new java.util.HashSet<>(java.util.List.of(first.get(10, TimeUnit.SECONDS),
                            second.get(10, TimeUnit.SECONDS))));
        }
        assertEquals(1L, inspector.queryForObject("""
                SELECT count(*) FROM commerce.store_operational_audit WHERE tenant_id = ? AND store_id = ?
                """, Long.class, tenant, store));
    }

    @Test
    void adminCannotReuseConditionAfterLosingAndRegainingAdministration() {
        UUID admin = user();
        UUID peer = user();
        UUID member = user();
        UUID tenant = tenant(admin);
        UUID store = operationalStore(tenant, admin);
        assign(transaction, runtime, tenant, admin, peer, "ADMIN");
        assign(transaction, runtime, tenant, admin, member, "MEMBER");
        String original = operationalEtag(tenant, store, admin, member);
        assign(transaction, runtime, tenant, peer, admin, "MEMBER");
        assertSqlState("P2002", () ->
                operationalChange(tenant, store, admin, member, original, "ASSIGN", "OPERADOR_CAJA", null));
        assign(transaction, runtime, tenant, peer, admin, "ADMIN");
        assertSqlState("P2012", () ->
                operationalChange(tenant, store, admin, member, original, "ASSIGN", "OPERADOR_CAJA", null));
        operationalChange(tenant, store, admin, member, operationalEtag(tenant, store, admin, member),
                "ASSIGN", "OPERADOR_CAJA", null);
    }

    @Test
    void adminLosingMembershipWhileWaitingForOperationalMutexCannotGrant() throws Exception {
        UUID admin = user();
        UUID actingAdmin = user();
        UUID member = user();
        UUID tenant = tenant(admin);
        UUID store = operationalStore(tenant, admin);
        assign(transaction, runtime, tenant, admin, actingAdmin, "ADMIN");
        assign(transaction, runtime, tenant, admin, member, "MEMBER");
        String initial = operationalEtag(tenant, store, actingAdmin, member);
        var waiter = new CompletableFuture<Integer>();
        var remote = runtimeConnection();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var writing = transaction.execute(status -> {
                context(runtime, admin, tenant);
                runtime.queryForList("SELECT commerce.lock_tenant(?)", tenant);
                var pending = executor.submit(() -> remote.tx().executeWithoutResult(ignored -> {
                    waiter.complete(remote.jdbc().queryForObject("SELECT pg_backend_pid()", Integer.class));
                    operationalContext(remote.jdbc(), tenant, store, actingAdmin);
                    invokeOperationalChange(remote.jdbc(), tenant, store, member, initial, "ASSIGN", "OPERADOR_CAJA", null);
                }));
                awaitLock(waiter);
                runtime.queryForList("SELECT commerce.revoke_membership(?, ?)", tenant, actingAdmin);
                return pending;
            });
            assertWaitingFailure("P2001", writing);
        }
        assertEquals(0L, operationalAuditCount(tenant, store));
    }

    @Test
    void concurrentTargetSuspensionAndGrantFollowBothCommitOrders() throws Exception {
        UUID admin = user();
        UUID member = user();
        UUID tenant = tenant(admin);
        UUID store = operationalStore(tenant, admin);
        assign(transaction, runtime, tenant, admin, member, "MEMBER");
        String initial = operationalEtag(tenant, store, admin, member);
        var operatorSource = operator.getDataSource();
        var operatorTx = new TransactionTemplate(new DataSourceTransactionManager(operatorSource));
        var grantWaiter = new CompletableFuture<Integer>();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var deniedGrant = operatorTx.execute(status -> {
                operator.queryForObject("SELECT commerce.suspend_global_user(?)", Boolean.class, member);
                var pending = executor.submit(() -> transaction.executeWithoutResult(ignored -> {
                    grantWaiter.complete(runtime.queryForObject("SELECT pg_backend_pid()", Integer.class));
                    operationalContext(tenant, store, admin);
                    invokeOperationalChange(runtime, tenant, store, member, initial, "ASSIGN", "OPERADOR_CAJA", null);
                }));
                awaitLock(grantWaiter);
                return pending;
            });
            assertWaitingFailure("P2012", deniedGrant);
            assertEquals(0L, operationalAuditCount(tenant, store));

            inspector.update("UPDATE commerce.global_user SET status = 'ACTIVE' WHERE id = ?", member);
            String refreshed = operationalEtag(tenant, store, admin, member);
            var suspendWaiter = new CompletableFuture<Integer>();
            var pendingSuspension = transaction.execute(status -> {
                operationalContext(tenant, store, admin);
                invokeOperationalChange(runtime, tenant, store, member, refreshed, "ASSIGN", "OPERADOR_CAJA", null);
                var pending = executor.submit(() -> operatorTx.execute(ignored -> {
                    suspendWaiter.complete(operator.queryForObject("SELECT pg_backend_pid()", Integer.class));
                    return operator.queryForObject("SELECT commerce.suspend_global_user(?)", Boolean.class, member);
                }));
                awaitLock(suspendWaiter);
                return pending;
            });
            assertTrue(pendingSuspension.get(15, TimeUnit.SECONDS));
        }
        assertEquals(List.of("GRANTED", "REVOKED"), inspector.queryForList("""
                SELECT action FROM commerce.store_operational_audit
                WHERE tenant_id = ? AND store_id = ? ORDER BY revision
                """, String.class, tenant, store));
        assertEquals("GLOBAL_SUSPENSION", inspector.queryForObject("""
                SELECT reason FROM commerce.store_operational_audit
                WHERE tenant_id = ? AND store_id = ? AND action = 'REVOKED'
                """, String.class, tenant, store));
        inspector.update("UPDATE commerce.global_user SET status = 'ACTIVE' WHERE id = ?", member);
        assertSqlState("P2001", () -> operationalRole(tenant, store, member));
    }

    @Test
    void membershipRecoveryAndDemotionDoNotRestoreAssignmentsOrOldConditions() {
        UUID admin = user();
        UUID member = user();
        UUID tenant = tenant(admin);
        UUID otherTenant = tenant(admin);
        UUID store = operationalStore(tenant, admin);
        UUID neverAssigned = operationalStore(tenant, admin);
        UUID unaffectedStore = operationalStore(otherTenant, admin);
        assign(transaction, runtime, tenant, admin, member, "MEMBER");
        assign(transaction, runtime, otherTenant, admin, member, "MEMBER");
        operationalChange(otherTenant, unaffectedStore, admin, member,
                operationalEtag(otherTenant, unaffectedStore, admin, member), "ASSIGN", "OPERADOR_CAJA", null);
        for (String transition : List.of("REVOKE", "ADMIN")) {
            String absent = operationalEtag(tenant, neverAssigned, admin, member);
            operationalChange(tenant, store, admin, member, operationalEtag(tenant, store, admin, member),
                    "ASSIGN", "OPERADOR_CAJA", null);
            String grant = operationalEtag(tenant, store, admin, member);
            if (transition.equals("REVOKE")) {
                transaction.executeWithoutResult(status -> {
                    context(runtime, admin, tenant);
                    runtime.queryForList("SELECT commerce.revoke_membership(?, ?)", tenant, member);
                });
            } else {
                assign(transaction, runtime, tenant, admin, member, transition);
            }
            assign(transaction, runtime, tenant, admin, member, "MEMBER");
            assertSqlState("P2012", () ->
                    operationalChange(tenant, store, admin, member, grant, "ASSIGN", "OPERADOR_CAJA", null));
            assertSqlState("P2012", () ->
                    operationalChange(tenant, neverAssigned, admin, member, absent, "ASSIGN", "OPERADOR_CAJA", null));
            assertEquals(0L, operationalAuditCount(tenant, neverAssigned));
            assertSqlState("P2001", () -> operationalRole(tenant, store, member));
            assertEquals("OPERADOR_CAJA", operationalRole(otherTenant, unaffectedStore, member));
        }
        assertEquals(List.of("MEMBERSHIP_REVOKED", "PROMOTED_TO_ADMIN"), inspector.queryForList("""
                SELECT reason FROM commerce.store_operational_audit WHERE tenant_id = ? AND store_id = ?
                    AND action = 'REVOKED' ORDER BY revision
                """, String.class, tenant, store));
    }

    @Test
    void staleSameAdminConcurrentRetirementCannotUndoCommittedRoleChange() throws Exception {
        UUID admin = user();
        UUID member = user();
        UUID tenant = tenant(admin);
        UUID store = operationalStore(tenant, admin);
        assign(transaction, runtime, tenant, admin, member, "MEMBER");
        operationalChange(tenant, store, admin, member, operationalEtag(tenant, store, admin, member),
                "ASSIGN", "OPERADOR_CAJA", null);
        String initial = operationalEtag(tenant, store, admin, member);
        var waiter = new CompletableFuture<Integer>();
        var remote = runtimeConnection();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var retirement = transaction.execute(status -> {
                operationalContext(tenant, store, admin);
                invokeOperationalChange(runtime, tenant, store, member, initial, "ASSIGN", "RESPONSABLE_SUCURSAL", null);
                var pending = executor.submit(() -> remote.tx().executeWithoutResult(ignored -> {
                    waiter.complete(remote.jdbc().queryForObject("SELECT pg_backend_pid()", Integer.class));
                    operationalContext(remote.jdbc(), tenant, store, admin);
                    invokeOperationalChange(remote.jdbc(), tenant, store, member, initial, "REVOKE", null, "SECURITY");
                }));
                awaitLock(waiter);
                return pending;
            });
            assertWaitingFailure("P2012", retirement);
        }
        assertEquals("RESPONSABLE_SUCURSAL", operationalRole(tenant, store, member));
        assertEquals(2L, operationalAuditCount(tenant, store));
    }

    private static void assertWaitingFailure(String code, java.util.concurrent.Future<?> operation) {
        var failure = assertThrows(java.util.concurrent.ExecutionException.class,
                () -> operation.get(15, TimeUnit.SECONDS));
        var databaseFailure = assertInstanceOf(DataAccessException.class, failure.getCause());
        assertEquals(code, ((java.sql.SQLException) databaseFailure.getMostSpecificCause()).getSQLState());
    }

    private record RuntimeConnection(JdbcTemplate jdbc, TransactionTemplate tx) {}

    private static RuntimeConnection runtimeConnection() {
        var source = DatabaseRoles.datasource(POSTGRES, DatabaseRoles.RUNTIME, DatabaseRoles.RUNTIME_PASSWORD);
        return new RuntimeConnection(new JdbcTemplate(source),
                new TransactionTemplate(new DataSourceTransactionManager(source)));
    }

    private static long operationalAuditCount(UUID tenant, UUID store) {
        return inspector.queryForObject("""
                SELECT count(*) FROM commerce.store_operational_audit WHERE tenant_id = ? AND store_id = ?
                """, Long.class, tenant, store);
    }

    @Test
    void auditFailureRollsBackGrantAndLeavesOriginalConditionUsable() {
        UUID admin = user();
        UUID member = user();
        UUID tenant = tenant(admin);
        UUID store = operationalStore(tenant, admin);
        assign(transaction, runtime, tenant, admin, member, "MEMBER");
        String initial = operationalEtag(tenant, store, admin, member);
        inspector.execute("""
                ALTER TABLE commerce.store_operational_audit ADD CONSTRAINT test_reject_operational_audit
                CHECK (target_user_id <> '%s'::uuid)
                """.formatted(member));
        try {
            assertSqlState("23514", () ->
                    operationalChange(tenant, store, admin, member, initial, "ASSIGN", "OPERADOR_CAJA", null));
            assertEquals(initial, operationalEtag(tenant, store, admin, member));
            assertSqlState("P2001", () -> operationalRole(tenant, store, member));
        } finally {
            inspector.execute("ALTER TABLE commerce.store_operational_audit DROP CONSTRAINT test_reject_operational_audit");
        }
        operationalChange(tenant, store, admin, member, initial, "ASSIGN", "OPERADOR_CAJA", null);
    }

    @Test
    void roleGrantsCannotSetEpochsOnInsert() {
        assertFalse(inspector.queryForObject("""
                SELECT has_column_privilege('commerce_operator', 'commerce.global_user', 'access_epoch', 'INSERT')
                    OR has_column_privilege('commerce_tenant_mutator', 'commerce.tenant_membership', 'access_epoch', 'INSERT')
                """, Boolean.class));
    }

    @Test
    void operationalPrivilegesScopeRowsAndProtectTheAudit() {
        UUID admin = user();
        UUID member = user();
        UUID foreignMember = user();
        UUID tenant = tenant(admin);
        UUID foreignTenant = tenant(foreignMember);
        UUID store = operationalStore(tenant, admin);
        UUID otherStore = operationalStore(tenant, admin);
        UUID foreignStore = operationalStore(foreignTenant, foreignMember);
        assign(transaction, runtime, tenant, admin, member, "MEMBER");
        operationalChange(tenant, store, admin, member, operationalEtag(tenant, store, admin, member),
                "ASSIGN", "OPERADOR_CAJA", null);

        for (String role : List.of("reader", "writer", "identity", "membership")) {
            assertSqlState("42501", () -> runtime.execute("SET ROLE commerce_operational_" + role));
            assertSqlState("42501", () -> operator.execute("SET ROLE commerce_operational_" + role));
        }
        assertSqlState("42501", () -> runtime.queryForList(
                "SELECT * FROM commerce.read_operational_assignment(?, ?, ?)", tenant, store, member));
        assertSqlState("42501", () -> runtime.queryForList(
                "SELECT commerce.withdraw_suspended_operational_assignments()"));
        assertSqlState("42501", () -> operator.queryForList(
                "SELECT commerce.withdraw_suspended_operational_assignments()"));
        assertSqlState("42501", () -> runtime.update("UPDATE commerce.store_operational_assignment SET revision = 9"));
        assertSqlState("42501", () -> runtime.update("DELETE FROM commerce.store_operational_assignment"));
        assertSqlState("42501", () -> runtime.queryForList("SELECT * FROM commerce.store_operational_audit"));
        for (JdbcTemplate direct : List.of(runtime, operator)) {
            assertSqlState("42501", () -> direct.update("UPDATE commerce.store_operational_audit SET revision = 9"));
            assertSqlState("42501", () -> direct.update("DELETE FROM commerce.store_operational_audit"));
            assertSqlState("42501", () -> direct.execute("TRUNCATE commerce.store_operational_audit"));
            assertSqlState("42501", () -> direct.update("""
                    INSERT INTO commerce.store_operational_audit(tenant_id, store_id, target_user_id, revision,
                        actor_user_id, action, new_role) VALUES (?, ?, ?, 9, ?, 'GRANTED', 'OPERADOR_CAJA')
                    """, tenant, store, member, admin));
        }
        String insert = """
                INSERT INTO commerce.store_operational_assignment(tenant_id, store_id, user_id, role, status, revision)
                VALUES (?, ?, ?, 'OPERADOR_CAJA', 'ACTIVE', 1)
                """;
        assertSqlState("42501", () -> runtime.update(insert, tenant, store, member));
        assertSqlState("23503", () -> inspector.update(insert, tenant, foreignStore, member));
        assertSqlState("23503", () -> inspector.update(insert, tenant, store, foreignMember));
        assertSqlState("23503", () -> inspector.update("""
                INSERT INTO commerce.store_operational_audit(tenant_id, store_id, target_user_id, revision,
                    actor_user_id, action, new_role) VALUES (?, ?, ?, 9, ?, 'GRANTED', 'OPERADOR_CAJA')
                """, tenant, foreignStore, member, admin));

        Integer pid = runtime.queryForObject("SELECT pg_backend_pid()", Integer.class);
        assertEquals("OPERADOR_CAJA", operationalRole(tenant, store, member));
        assertEquals(pid, runtime.queryForObject("SELECT pg_backend_pid()", Integer.class));
        assertSqlState("P2010", () -> runtime.queryForObject(
                "SELECT commerce.get_operational_access(?, ?)", String.class, tenant, store));
        transaction.executeWithoutResult(status -> {
            operationalContext(tenant, store, member);
            assertEquals("OPERADOR_CAJA", runtime.queryForObject(
                    "SELECT commerce.get_operational_access(?, ?)", String.class, tenant, store));
            status.setRollbackOnly();
        });
        assertEquals(pid, runtime.queryForObject("SELECT pg_backend_pid()", Integer.class));
        assertSqlState("P2010", () -> runtime.queryForObject(
                "SELECT commerce.get_operational_access(?, ?)", String.class, tenant, store));
        assertSqlState("P2001", () -> operationalRole(foreignTenant, foreignStore, member));
        assertSqlState("P2001", () -> operationalRole(tenant, otherStore, member));

        var inspectorTx = new TransactionTemplate(new DataSourceTransactionManager(inspector.getDataSource()));
        inspectorTx.executeWithoutResult(status -> {
            inspector.execute("SET LOCAL ROLE commerce_operational_reader");
            assertOperationalRows(0L);
            context(inspector, admin, tenant);
            inspector.queryForObject("SELECT set_config('commerce.store_id', ?, true)", String.class, store.toString());
            assertOperationalRows(1L);
            inspector.queryForObject("SELECT set_config('commerce.store_id', ?, true)", String.class, otherStore.toString());
            assertOperationalRows(0L);
            context(inspector, admin, foreignTenant);
            inspector.queryForObject("SELECT set_config('commerce.store_id', ?, true)", String.class, store.toString());
            assertOperationalRows(0L);
        });
        assertSqlState("42501", () -> inspectorTx.executeWithoutResult(status -> {
            inspector.execute("SET LOCAL ROLE commerce_operational_writer");
            context(inspector, admin, tenant);
            inspector.queryForObject("SELECT set_config('commerce.store_id', ?, true)", String.class, otherStore.toString());
            inspector.update(insert, tenant, store, member);
        }));
        assertSqlState("42501", () -> inspectorTx.executeWithoutResult(status -> {
            inspector.execute("SET LOCAL ROLE commerce_operational_writer");
            context(inspector, admin, tenant);
            inspector.queryForObject("SELECT set_config('commerce.store_id', ?, true)", String.class, store.toString());
            inspector.update("""
                    INSERT INTO commerce.store_operational_audit(tenant_id, store_id, target_user_id, revision,
                        actor_user_id, action, new_role) VALUES (?, ?, ?, 9, ?, 'GRANTED', 'OPERADOR_CAJA')
                    """, tenant, store, member, member);
        }));
        assertEquals(1L, inspector.queryForObject("""
                SELECT count(*) FROM commerce.store_operational_audit WHERE tenant_id = ? AND store_id = ?
                """, Long.class, tenant, store));
    }

    private static void assertOperationalRows(long expected) {
        assertEquals(expected, inspector.queryForObject(
                "SELECT count(user_id) FROM commerce.store_operational_assignment", Long.class));
        assertEquals(expected, inspector.queryForObject(
                "SELECT count(target_user_id) FROM commerce.store_operational_audit", Long.class));
    }

    private static String grantOutcome(TransactionTemplate tx, JdbcTemplate jdbc, UUID tenant, UUID store,
                                       UUID actor, UUID target, String etag, String role) {
        try {
            tx.executeWithoutResult(status -> {
                context(jdbc, actor, tenant);
                jdbc.queryForObject("SELECT set_config('commerce.store_id', ?, true)", String.class, store.toString());
                jdbc.queryForList("SELECT commerce.change_operational_assignment(?, ?, ?, ?, 'ASSIGN', ?, NULL)",
                        tenant, store, target, etag, role);
            });
            return "CONFIRMED";
        } catch (DataAccessException failure) {
            return ((java.sql.SQLException) failure.getMostSpecificCause()).getSQLState();
        }
    }

    private static UUID operationalStore(UUID tenant, UUID admin) {
        UUID store = UUID.randomUUID();
        transaction.executeWithoutResult(status -> {
            context(runtime, admin, tenant);
            runtime.update("INSERT INTO commerce.store(tenant_id, id, code, name) VALUES (?, ?, ?, 'Operational')",
                    tenant, store, store.toString().substring(0, 8).toUpperCase(java.util.Locale.ROOT));
        });
        return store;
    }

    private static void operationalContext(UUID tenant, UUID store, UUID actor) {
        operationalContext(runtime, tenant, store, actor);
    }

    private static void operationalContext(JdbcTemplate jdbc, UUID tenant, UUID store, UUID actor) {
        context(jdbc, actor, tenant);
        jdbc.queryForObject("SELECT set_config('commerce.store_id', ?, true)", String.class, store.toString());
    }

    private static String operationalEtag(UUID tenant, UUID store, UUID actor, UUID target) {
        return transaction.execute(status -> {
            operationalContext(tenant, store, actor);
            return runtime.queryForObject("SELECT etag FROM commerce.get_operational_assignment(?, ?, ?)",
                    String.class, tenant, store, target);
        });
    }

    private static String operationalRole(UUID tenant, UUID store, UUID actor) {
        return transaction.execute(status -> {
            operationalContext(tenant, store, actor);
            return runtime.queryForObject("SELECT commerce.get_operational_access(?, ?)", String.class, tenant, store);
        });
    }

    private static void operationalChange(UUID tenant, UUID store, UUID actor, UUID target, String etag,
                                          String action, String role, String reason) {
        transaction.executeWithoutResult(status -> {
            operationalContext(tenant, store, actor);
            invokeOperationalChange(runtime, tenant, store, target, etag, action, role, reason);
        });
    }

    private static void invokeOperationalChange(JdbcTemplate jdbc, UUID tenant, UUID store, UUID target, String etag,
                                                String action, String role, String reason) {
        jdbc.queryForList("SELECT commerce.change_operational_assignment(?, ?, ?, ?, ?, ?, ?)",
                tenant, store, target, etag, action, role, reason);
    }

    private static void assertSqlState(String expected, org.junit.jupiter.api.function.Executable action) {
        DataAccessException failure = assertThrows(DataAccessException.class, action);
        assertEquals(expected, ((java.sql.SQLException) failure.getMostSpecificCause()).getSQLState());
    }

    private static long countAllStores() {
        return runtime.queryForObject("SELECT count(*) FROM commerce.store", Long.class);
    }

    private static UUID user() {
        return operator.queryForObject("SELECT commerce.provision_global_user(?, ?)", UUID.class,
                "https://example.test", UUID.randomUUID().toString());
    }

    private static UUID tenant(UUID admin) {
        return operator.queryForObject("SELECT commerce.provision_tenant(?, ?)", UUID.class, "Test tenant", admin);
    }
}
