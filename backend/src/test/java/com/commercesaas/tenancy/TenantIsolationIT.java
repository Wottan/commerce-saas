package com.commercesaas.tenancy;

import java.util.UUID;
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
        var flyway = Flyway.configure().dataSource(migrator).load();
        assertEquals(1, flyway.migrate().migrationsExecuted);
        assertEquals(0, flyway.migrate().migrationsExecuted);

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
        assertEquals(existing, runtime.queryForObject(
                "SELECT user_id FROM commerce.external_identity WHERE subject = 'preexisting'", UUID.class));
        assertEquals(existing.toString(), runtime.queryForObject(
                "SELECT principal_name FROM commerce.spring_session WHERE session_id = ?", String.class, session));
        assertArrayEquals(new byte[] {0x12, 0x34}, runtime.queryForObject("""
                SELECT attribute_bytes FROM commerce.spring_session_attributes
                WHERE session_primary_id = ? AND attribute_name = 'preexisting'
                """, byte[].class, session));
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
        UUID member = user();
        UUID tenant = tenant(admin);
        UUID store = operationalStore(tenant, admin);
        UUID otherStore = operationalStore(tenant, admin);
        assign(transaction, runtime, tenant, admin, member, "MEMBER");

        String absent = operationalEtag(tenant, store, admin, member);
        operationalChange(tenant, store, admin, member, absent, "ASSIGN", "OPERADOR_CAJA", null);
        String granted = operationalEtag(tenant, store, admin, member);
        assertSqlState("P2012", () ->
                operationalChange(tenant, store, admin, member, absent, "ASSIGN", "OPERADOR_CAJA", null));
        assertSqlState("P2001", () -> operationalRole(tenant, otherStore, member));
        assertEquals("OPERADOR_CAJA", operationalRole(tenant, store, member));

        operationalChange(tenant, store, admin, member, granted, "REVOKE", null, "ACCESS_REVIEW");
        String revoked = operationalEtag(tenant, store, admin, member);
        assertSqlState("P2012", () ->
                operationalChange(tenant, store, admin, member, granted, "ASSIGN", "OPERADOR_CAJA", null));
        assertSqlState("P2001", () -> operationalRole(tenant, store, member));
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
        context(runtime, actor, tenant);
        runtime.queryForObject("SELECT set_config('commerce.store_id', ?, true)", String.class, store.toString());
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
            runtime.queryForList("SELECT commerce.change_operational_assignment(?, ?, ?, ?, ?, ?, ?)",
                    tenant, store, target, etag, action, role, reason);
        });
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
