package com.commercesaas.tenancy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.UUID;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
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
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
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
            DockerImageName.parse(System.getProperty("postgres.test.image", "postgres@sha256:e7642ac3e515e24afb33f63eb6a21f3326e4c0ae6110129f5ef206ee48502c93"))
                    .asCompatibleSubstituteFor("postgres"))
            .withCreateContainerCmdModifier(command -> command.getHostConfig().withPortBindings(
                    new PortBinding(Ports.Binding.bindIpAndPort("127.0.0.1", 0), ExposedPort.tcp(5432)))));
    @TempDir static Path migrationFixture;
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final SecureRandom RANDOM = new SecureRandom();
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

        assertEquals(1, Flyway.configure().dataSource(migrator).target("6").load().migrate().migrationsExecuted);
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

        operationalChange(legacyTenant, legacyStore, existing, legacyMember,
                operationalEtag(legacyTenant, legacyStore, existing, legacyMember),
                "ASSIGN", "RESPONSABLE_SUCURSAL", null);
        String v6Tag = operationalEtag(legacyTenant, legacyStore, existing, legacyMember);
        var v6Audit = inspector.queryForList("SELECT * FROM commerce.store_operational_audit ORDER BY id");
        assertEquals(1, Flyway.configure().dataSource(migrator).target("7").load().migrate().migrationsExecuted);
        createRegister(legacyTenant, legacyStore, existing, "PREV8", "Caja previa a V8");
        var legacyRegisters = inspector.queryForList("SELECT * FROM commerce.store_cash_register ORDER BY id");
        var legacyAudit = inspector.queryForList("SELECT * FROM commerce.store_cash_register_audit ORDER BY id");
        var checksums = migrationChecksums();
        String currentCashDefinition = cashDefinition();
        try (var migrations = Files.list(Path.of("src/main/resources/db/migration"))) {
            for (Path migration : migrations.toList()) {
                Path copy = migrationFixture.resolve(migration.getFileName());
                if (migration.getFileName().toString().startsWith("V8__")) {
                    Files.writeString(copy, Files.readString(migration) + "\nSELECT 1 / 0;\n");
                } else {
                    Files.copy(migration, copy);
                }
            }
        }
        var failing = Flyway.configure().dataSource(migrator)
                .locations("filesystem:" + migrationFixture.toAbsolutePath()).target("8").load();
        var rollback = assertThrows(FlywayException.class, failing::migrate);
        assertTrue(rollback.getMessage().contains("22012"), rollback::getMessage);
        assertNull(inspector.queryForObject("SELECT to_regclass('commerce.pos_terminal')::text", String.class));
        assertEquals(currentCashDefinition, cashDefinition());
        assertEquals(checksums, migrationChecksums());

        var v8 = Flyway.configure().dataSource(migrator).target("8").load();
        assertEquals(1, v8.migrate().migrationsExecuted);
        assertEquals(checksums, migrationChecksums());
        assertEquals(legacyRegisters, inspector.queryForList("SELECT * FROM commerce.store_cash_register ORDER BY id"));
        assertEquals(legacyAudit, inspector.queryForList("SELECT * FROM commerce.store_cash_register_audit ORDER BY id"));
        assertEquals(before, v5Snapshot(legacyTenant, legacySibling));
        assertEquals(v6Tag, operationalEtag(legacyTenant, legacyStore, existing, legacyMember));
        assertEquals(v6Audit, inspector.queryForList("SELECT * FROM commerce.store_operational_audit ORDER BY id"));
        assertEquals("RESPONSABLE_SUCURSAL", operationalRole(legacyTenant, legacyStore, legacyMember));

        verifyV9Upgrade(migrator);
        var flyway = Flyway.configure().dataSource(migrator).load();
        assertEquals(0, flyway.migrate().migrationsExecuted);
    }


    private static void verifyV9Upgrade(javax.sql.DataSource migrator) throws Exception {
        PosScope scope = posScope();
        PosScope other = posScope();
        UUID register = (UUID) createRegister(scope.tenant(), scope.store(), scope.actor(), "V8", "Caja anterior").get("register_id");
        String authorized = pos(scope, "APPLY", posProof("ENROLL",
                posIssueEnrollment(scope, UUID.randomUUID(), posFixtureKey()))).required("id").asText();
        pos(scope, "APPLY", posAuthorization(scope, authorized, register));
        String revoked = pos(scope, "APPLY", posProof("ENROLL",
                posIssueEnrollment(scope, UUID.randomUUID(), posFixtureKey()))).required("id").asText();
        pos(scope, "APPLY", JSON.createObjectNode().put("action", "REVOKE").put("terminalId", revoked).put("reason", "OTHER"));
        pos(other, "APPLY", posProof("ENROLL",
                posIssueEnrollment(other, UUID.randomUUID(), posFixtureKey())));
        var original = posOriginalSnapshot();
        var originalSchema = posSchemaSnapshot();
        var history = inspector.queryForList("""
                SELECT version, checksum, installed_rank FROM public.flyway_schema_history ORDER BY installed_rank
                """);
        Path failure = Files.createDirectory(migrationFixture.resolve("v9-failure"));
        try (var migrations = Files.list(Path.of("src/main/resources/db/migration"))) {
            for (Path migration : migrations.toList()) {
                Path copy = failure.resolve(migration.getFileName());
                if (migration.getFileName().toString().startsWith("V9__")) {
                    Files.writeString(copy, Files.readString(migration) + "\nSELECT 1 / 0;\n");
                } else {
                    Files.copy(migration, copy);
                }
            }
        }
        var failed = assertThrows(FlywayException.class, () -> Flyway.configure().dataSource(migrator)
                .locations("filesystem:" + failure.toAbsolutePath()).load().migrate());
        assertTrue(failed.getMessage().contains("22012"), failed::getMessage);
        assertEquals(original, posOriginalSnapshot());
        assertEquals(originalSchema, posSchemaSnapshot());
        assertEquals(history, inspector.queryForList("""
                SELECT version, checksum, installed_rank FROM public.flyway_schema_history ORDER BY installed_rank
                """));
        assertEquals(0L, inspector.queryForObject("""
                SELECT count(*) FROM information_schema.columns WHERE table_schema = 'commerce'
                AND column_name IN ('offline_designated','previous_offline_designated','new_offline_designated')
                """, Long.class));
        assertNull(inspector.queryForObject("SELECT to_regclass('commerce.pos_terminal_one_offline_per_store')::text", String.class));
        assertEquals(1, Flyway.configure().dataSource(migrator).load().migrate().migrationsExecuted);
        assertEquals(original, posOriginalSnapshot());
        assertEquals(originalSchema, posSchemaSnapshot());
        assertEquals(history, inspector.queryForList("""
                SELECT version, checksum, installed_rank FROM public.flyway_schema_history
                WHERE version <> '9' ORDER BY installed_rank
                """));
        assertEquals(0L, inspector.queryForObject("SELECT count(*) FROM commerce.pos_terminal WHERE offline_designated", Long.class));
        assertEquals(0L, inspector.queryForObject("""
                SELECT count(*) FROM commerce.pos_audit_event WHERE previous_offline_designated OR new_offline_designated
                """, Long.class));
        assertTrue(inspector.queryForObject("""
                SELECT has_column_privilege('commerce_pos_writer','commerce.pos_terminal','offline_designated','UPDATE')
                    AND has_column_privilege('commerce_pos_writer','commerce.pos_audit_event','new_offline_designated','INSERT')
                    AND NOT has_any_column_privilege('commerce_pos_writer','commerce.pos_audit_event','UPDATE')
                    AND NOT has_any_column_privilege('commerce_app','commerce.pos_terminal','UPDATE')
                    AND NOT has_any_column_privilege('commerce_app','commerce.pos_audit_event','INSERT')
                    AND NOT has_schema_privilege('commerce_pos_writer','commerce','CREATE')
                    AND NOT has_schema_privilege('commerce_pos_reader','commerce','CREATE')
                    AND NOT (SELECT rolbypassrls FROM pg_roles WHERE rolname = 'commerce_migrator')
                """, Boolean.class));
        var audit = pos(scope, "AUDIT", JSON.createObjectNode()).required("items");
        for (JsonNode event : audit) {
            assertEquals("ENROLLED".equals(event.required("action").asText()),
                    event.required("previousOfflineDesignated").isNull());
            if (!event.required("previousOfflineDesignated").isNull())
                assertFalse(event.required("previousOfflineDesignated").asBoolean());
            assertFalse(event.required("newOfflineDesignated").asBoolean());
        }
    }

    private static List<List<String>> posOriginalSnapshot() {
        return List.of(
                inspector.queryForList("SELECT (to_jsonb(t) - 'offline_designated')::text FROM commerce.pos_terminal t ORDER BY id", String.class),
                inspector.queryForList("""
                        SELECT (to_jsonb(a) - 'previous_offline_designated' - 'new_offline_designated')::text
                        FROM commerce.pos_audit_event a ORDER BY id
                        """, String.class),
                inspector.queryForList("SELECT to_jsonb(i)::text FROM commerce.pos_installation i ORDER BY id", String.class),
                inspector.queryForList("SELECT to_jsonb(k)::text FROM commerce.pos_installation_key k ORDER BY key_sha256", String.class),
                inspector.queryForList("SELECT to_jsonb(r)::text FROM commerce.store_cash_register r ORDER BY id", String.class));
    }

    private static List<List<Map<String, Object>>> posSchemaSnapshot() {
        return List.of(
                inspector.queryForList("""
                        SELECT c.relname, c.relowner, c.relacl::text, c.relrowsecurity, c.relforcerowsecurity
                        FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
                        WHERE n.nspname = 'commerce' AND c.relkind = 'r' AND c.relname LIKE 'pos_%'
                        ORDER BY c.relname
                        """),
                inspector.queryForList("""
                        SELECT policyname, tablename, permissive, roles::text, cmd, qual, with_check
                        FROM pg_policies WHERE schemaname = 'commerce' AND tablename LIKE 'pos_%'
                        ORDER BY tablename, policyname
                        """),
                inspector.queryForList("""
                        SELECT p.proname, p.proowner, p.proacl::text, p.prosecdef, p.proconfig::text,
                            pg_get_function_identity_arguments(p.oid) AS arguments
                        FROM pg_proc p JOIN pg_namespace n ON n.oid = p.pronamespace
                        WHERE n.nspname = 'commerce' AND p.proname LIKE 'pos_%' ORDER BY p.proname, arguments
                        """));
    }

    private static List<Map<String, Object>> migrationChecksums() {
        return inspector.queryForList("""
                SELECT version, checksum FROM public.flyway_schema_history
                WHERE version IN ('1','2','3','4','5','6','7') ORDER BY installed_rank
                """);
    }

    private static String cashDefinition() {
        return inspector.queryForObject("""
                SELECT pg_get_functiondef(
                    'commerce.change_cash_register(uuid,uuid,uuid,text,text,text,text)'::regprocedure)
                """, String.class);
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

    @Test
    void cashRegisterEffectivePrivilegeMatrixUsesSeparateOwnersAndScopedPolicies() {
        assertEquals(List.of("commerce_migrator", "commerce_migrator"), inspector.queryForList("""
                SELECT pg_get_userbyid(relowner) FROM pg_class
                WHERE oid IN ('commerce.store_cash_register'::regclass, 'commerce.store_cash_register_audit'::regclass)
                  AND relrowsecurity AND relforcerowsecurity ORDER BY relname
                """, String.class));
        assertEquals(List.of("commerce_cash_register_writer", "commerce_cash_register_writer",
                "commerce_cash_register_reader", "commerce_cash_register_reader", "commerce_cash_register_reader",
                "commerce_cash_register_reader"), inspector.queryForList("""
                SELECT pg_get_userbyid(proowner) FROM pg_proc
                WHERE pronamespace = 'commerce'::regnamespace AND prosecdef AND proname IN (
                    'get_cash_register', 'list_cash_registers', 'list_cash_register_history',
                    'list_cash_register_audit', 'create_cash_register', 'change_cash_register')
                ORDER BY proname
                """, String.class));
        assertEquals(List.of("cash_register_audit_insert", "cash_register_audit_select",
                "cash_register_insert", "cash_register_select", "cash_register_update", "pos_read_register"),
                inspector.queryForList("""
                        SELECT policyname FROM pg_policies WHERE schemaname = 'commerce'
                          AND tablename IN ('store_cash_register', 'store_cash_register_audit') ORDER BY policyname
                        """, String.class));

        for (String role : List.of("commerce_cash_register_reader", "commerce_cash_register_writer")) {
            assertTrue(inspector.queryForObject("""
                    SELECT pg_has_role('commerce_migrator', ?, 'SET')
                       AND NOT pg_has_role('commerce_migrator', ?, 'USAGE')
                       AND NOT pg_has_role('commerce_app', ?, 'SET')
                       AND NOT pg_has_role('commerce_operator', ?, 'SET')
                    """, Boolean.class, role, role, role, role));
            assertTrue(inspector.queryForObject("""
                    SELECT has_function_privilege(?, 'commerce.get_operational_access(uuid,uuid)', 'EXECUTE')
                       AND has_function_privilege(?, 'commerce.context_uuid(text)', 'EXECUTE')
                       AND NOT has_function_privilege(?, 'commerce.require_operational_tenant(uuid,uuid,boolean)', 'EXECUTE')
                       AND NOT has_schema_privilege(?, 'commerce', 'CREATE')
                       AND NOT has_table_privilege(?, 'commerce.store_cash_register', 'DELETE,TRUNCATE')
                       AND NOT has_any_column_privilege(?, 'commerce.store_cash_register_audit', 'UPDATE')
                    """, Boolean.class, role, role, role, role, role, role));
        }
        assertTrue(inspector.queryForObject("""
                SELECT has_column_privilege('commerce_cash_register_reader',
                    'commerce.store_cash_register_audit','actor_user_id','SELECT')
                  AND NOT has_any_column_privilege('commerce_cash_register_reader',
                    'commerce.store_cash_register','UPDATE')
                  AND NOT has_any_column_privilege('commerce_cash_register_writer',
                    'commerce.store_cash_register_audit','SELECT')
                  AND NOT has_function_privilege('commerce_cash_register_writer',
                    'commerce.list_cash_register_audit(uuid,uuid,timestamptz,uuid,integer)','EXECUTE')
                  AND has_column_privilege('commerce_pos_reader','commerce.store_cash_register','state','SELECT')
                  AND NOT has_any_column_privilege('commerce_pos_reader','commerce.store_cash_register','UPDATE')
                  AND has_column_privilege('commerce_pos_writer','commerce.store_cash_register','state','SELECT')
                  AND NOT has_any_column_privilege('commerce_pos_writer','commerce.store_cash_register','UPDATE')
                  AND has_column_privilege('commerce_cash_register_writer','commerce.store_cash_register','name','UPDATE')
                  AND NOT has_column_privilege('commerce_cash_register_writer','commerce.store_cash_register','code','UPDATE')
                """, Boolean.class));
    }

    @Test
    void cashRegisterRlsRejectsDirectDmlCrossedKeysAndStaleConnectionContext() {
        UUID admin = user();
        UUID otherActor = user();
        UUID tenant = tenant(admin);
        UUID store = operationalStore(tenant, admin);
        UUID otherStore = operationalStore(tenant, admin);
        UUID foreignStore = operationalStore(tenant(otherActor), otherActor);
        UUID register = (UUID) createRegister(tenant, store, admin, "RLS", "Caja").get("register_id");
        String registerInsert = """
                INSERT INTO commerce.store_cash_register
                    (tenant_id, store_id, code, name, original_name, state, revision, created_at, updated_at)
                VALUES (?, ?, 'FOREIGN', 'Caja', 'Caja', 'ACTIVE', 1, now(), now())
                """;
        String eventInsert = """
                INSERT INTO commerce.store_cash_register_audit
                    (tenant_id, store_id, register_id, actor_user_id, revision,
                        occurred_at, action, previous_state, new_state, previous_name, new_name)
                VALUES (?, ?, ?, ?, 2, now(), 'RENAMED', 'ACTIVE', 'ACTIVE', 'Caja', 'Nueva')
                """;

        for (JdbcTemplate direct : List.of(runtime, operator)) {
            for (String role : List.of("reader", "writer")) {
                assertSqlState("42501", () -> direct.execute("SET ROLE commerce_cash_register_" + role));
            }
            assertSqlState("42501", () -> direct.update(registerInsert, tenant, store));
            assertSqlState("42501", () -> direct.queryForList("SELECT id FROM commerce.store_cash_register"));
            assertSqlState("42501", () -> direct.update("UPDATE commerce.store_cash_register SET name = 'Direct'"));
            assertSqlState("42501", () -> direct.update("DELETE FROM commerce.store_cash_register"));
            assertSqlState("42501", () -> direct.update(eventInsert, tenant, store, register, admin));
            assertSqlState("42501", () -> direct.queryForList("SELECT id FROM commerce.store_cash_register_audit"));
            assertSqlState("42501", () -> direct.queryForList(
                    "SELECT commerce.lock_cash_register_write(?, ?)", tenant, store));
        }
        assertSqlState("42501", () -> operator.queryForList(
                "SELECT * FROM commerce.get_cash_register(?, ?, ?)", tenant, store, register));
        assertSqlState("23503", () -> inspector.update(registerInsert, tenant, foreignStore));
        assertSqlState("23503", () -> inspector.update(eventInsert, tenant, otherStore, register, admin));

        var inspectorTx = new TransactionTemplate(new DataSourceTransactionManager(inspector.getDataSource()));
        inspectorTx.executeWithoutResult(status -> {
            inspector.execute("SET LOCAL ROLE commerce_cash_register_reader");
            assertRegisterRows(0L);
            operationalContext(inspector, tenant, store, admin);
            assertRegisterRows(1L);
            operationalContext(inspector, tenant, otherStore, admin);
            assertRegisterRows(0L);
            operationalContext(inspector, tenant, store, admin);
            inspector.queryForObject("SELECT set_config('commerce.actor_id', 'invalid', true)", String.class);
            assertRegisterRows(0L);
        });
        assertSqlState("42501", () -> inspectorTx.executeWithoutResult(status -> {
            inspector.execute("SET LOCAL ROLE commerce_cash_register_writer");
            operationalContext(inspector, tenant, otherStore, admin);
            inspector.update(registerInsert, tenant, store);
        }));
        assertSqlState("42501", () -> inspectorTx.executeWithoutResult(status -> {
            inspector.execute("SET LOCAL ROLE commerce_cash_register_writer");
            operationalContext(inspector, tenant, store, admin);
            inspector.update(eventInsert, tenant, store, register, otherActor);
        }));

        Integer pid = runtime.queryForObject("SELECT pg_backend_pid()", Integer.class);
        assertNotNull(registerTag(tenant, store, admin, register));
        assertEquals(pid, runtime.queryForObject("SELECT pg_backend_pid()", Integer.class));
        assertSqlState("P2010", () -> runtime.queryForList(
                "SELECT * FROM commerce.get_cash_register(?, ?, ?)", tenant, store, register));
        transaction.executeWithoutResult(status -> {
            operationalContext(tenant, store, admin);
            assertEquals(1, runtime.queryForList(
                    "SELECT * FROM commerce.list_cash_registers(?, ?, NULL, 10)", tenant, store).size());
            status.setRollbackOnly();
        });
        assertEquals(pid, runtime.queryForObject("SELECT pg_backend_pid()", Integer.class));
        assertSqlState("P2010", () -> runtime.queryForList(
                "SELECT * FROM commerce.list_cash_registers(?, ?, NULL, 10)", tenant, store));
        assertSqlState("P2001", () -> registerTag(tenant, otherStore, admin, register));
    }

    @Test
    void cashRegisterFunctionsKeepTenantBoundariesForSharedAdministrator() {
        UUID admin = user();
        UUID firstTenant = tenant(admin);
        UUID secondTenant = tenant(admin);
        UUID firstStore = operationalStore(firstTenant, admin);
        UUID secondStore = operationalStore(secondTenant, admin);
        UUID first = (UUID) createRegister(firstTenant, firstStore, admin, "SHARED", "Primera").get("register_id");
        UUID second = (UUID) createRegister(secondTenant, secondStore, admin, "SHARED", "Segunda").get("register_id");
        String firstTag = registerTag(firstTenant, firstStore, admin, first);
        String secondTag = registerTag(secondTenant, secondStore, admin, second);
        assertNotNull(firstTag);
        assertNotNull(secondTag);
        assertNotEquals(first, second);
        assertTrue(cashAudit(firstTenant, firstStore, admin).getFirst().contains(first.toString()));
        assertTrue(cashAudit(secondTenant, secondStore, admin).getFirst().contains(second.toString()));

        assertSqlState("P2001", () -> registerTag(firstTenant, firstStore, admin, second));
        assertSqlState("P2001", () -> registerTag(secondTenant, secondStore, admin, first));
        assertSqlState("P2001", () -> changeRegister(firstTenant, firstStore, admin, second, "RENAME", "Cruce", secondTag));
        assertSqlState("P2001", () -> changeRegister(secondTenant, secondStore, admin, first, "RETIRE", "OTHER", firstTag));
        assertSqlState("P2001", () -> cashAudit(firstTenant, secondStore, admin));
        assertSqlState("P2001", () -> createRegister(firstTenant, secondStore, admin, "INVALID", "Cruce"));
        assertSqlState("P2001", () -> transaction.executeWithoutResult(status -> {
            operationalContext(firstTenant, firstStore, admin);
            runtime.queryForList("SELECT * FROM commerce.get_cash_register(?, ?, ?)", secondTenant, secondStore, second);
        }));
        assertSqlState("P2001", () -> transaction.executeWithoutResult(status -> {
            operationalContext(firstTenant, firstStore, admin);
            runtime.queryForList("SELECT * FROM commerce.list_cash_register_history(?, ?, ?, -1, 0)",
                    firstTenant, firstStore, second);
        }));
        assertSqlState("P2001", () -> transaction.executeWithoutResult(status -> {
            operationalContext(firstTenant, firstStore, admin);
            runtime.queryForList("SELECT * FROM commerce.list_cash_registers(?, ?, NULL, 0)", secondTenant, secondStore);
        }));
        assertSqlState("P2001", () -> transaction.executeWithoutResult(status -> {
            operationalContext(firstTenant, firstStore, admin);
            runtime.queryForList("SELECT commerce.change_cash_register(?, ?, ?, NULL, NULL, NULL, 'INVALID')",
                    firstTenant, firstStore, second);
        }));
        transaction.executeWithoutResult(status -> {
            operationalContext(firstTenant, firstStore, admin);
            var rows = runtime.queryForList("SELECT cursor_id FROM commerce.list_cash_registers(?, ?, NULL, 10)",
                    UUID.class, firstTenant, firstStore);
            assertEquals(List.of(first), rows);
        });
        assertEquals(firstTag, registerTag(firstTenant, firstStore, admin, first));
        assertEquals(secondTag, registerTag(secondTenant, secondStore, admin, second));
        assertEquals(1, cashAudit(firstTenant, firstStore, admin).size());
        assertEquals(1, cashAudit(secondTenant, secondStore, admin).size());
    }

    @Test
    void cashRegisterAuditDeniesRewriteAndEnforcesAuthorizationPrecedence() {
        UUID admin = user();
        UUID cashier = user();
        UUID tenant = tenant(admin);
        UUID store = operationalStore(tenant, admin);
        UUID register = (UUID) createRegister(tenant, store, admin, "AUDIT", "Caja").get("register_id");
        assign(transaction, runtime, tenant, admin, cashier, "MEMBER");
        operationalChange(tenant, store, admin, cashier, operationalEtag(tenant, store, admin, cashier),
                "ASSIGN", "OPERADOR_CAJA", null);
        assertSqlState("P2002", () -> transaction.executeWithoutResult(status -> {
            operationalContext(tenant, store, cashier);
            runtime.queryForList("SELECT * FROM commerce.list_cash_register_audit(?, ?, NULL, NULL, 0)", tenant, store);
        }));
        assertSqlState("P2002", () -> transaction.executeWithoutResult(status -> {
            operationalContext(tenant, store, cashier);
            runtime.queryForList("SELECT commerce.change_cash_register(?, ?, ?, NULL, NULL, NULL, 'INVALID')",
                    tenant, store, register);
        }));
        var inspectorTx = new TransactionTemplate(new DataSourceTransactionManager(inspector.getDataSource()));
        for (String role : List.of("commerce_app", "commerce_operator",
                "commerce_cash_register_reader", "commerce_cash_register_writer")) {
            for (String statement : List.of("UPDATE commerce.store_cash_register_audit SET result = 'CONFIRMED' WHERE false",
                    "DELETE FROM commerce.store_cash_register_audit WHERE false")) {
                assertSqlState("42501", () -> inspectorTx.executeWithoutResult(status -> {
                    inspector.execute("SET LOCAL ROLE " + role);
                    operationalContext(inspector, tenant, store, admin);
                    inspector.execute(statement);
                }));
            }
            assertEquals(Boolean.FALSE, inspector.queryForObject(
                    "SELECT has_table_privilege(?, 'commerce.store_cash_register_audit', 'TRUNCATE')",
                    Boolean.class, role));
        }
        assertEquals(1, cashAudit(tenant, store, admin).size());
    }

    private static void assertRegisterRows(long expected) {
        assertEquals(expected, inspector.queryForObject("SELECT count(id) FROM commerce.store_cash_register", Long.class));
        assertEquals(expected, inspector.queryForObject("SELECT count(id) FROM commerce.store_cash_register_audit", Long.class));
    }

    @Test
    void cashRegisterLifecycleKeepsCodeNameAtCreationAndAuditProjections() {
        UUID admin = user();
        UUID manager = user();
        UUID cashier = user();
        UUID member = user();
        UUID tenant = tenant(admin);
        UUID store = operationalStore(tenant, admin);
        UUID otherStore = operationalStore(tenant, admin);
        for (UUID target : List.of(manager, cashier, member)) {
            assign(transaction, runtime, tenant, admin, target, "MEMBER");
        }
        operationalChange(tenant, store, admin, manager, operationalEtag(tenant, store, admin, manager),
                "ASSIGN", "RESPONSABLE_SUCURSAL", null);
        operationalChange(tenant, store, admin, cashier, operationalEtag(tenant, store, admin, cashier),
                "ASSIGN", "OPERADOR_CAJA", null);
        var creation = createRegister(tenant, store, manager, " a-1 ", " Caja \uD83D\uDCB6 ");
        UUID register = (UUID) creation.get("register_id");
        assertEquals(true, creation.get("created"));
        assertEquals(true, createRegister(tenant, store, admin, "B-2", "Segunda").get("created"));
        assertEquals(true, createRegister(tenant, otherStore, admin, "A-1", "Otra").get("created"));
        assertNull(registerTag(tenant, store, cashier, register));
        assertSqlState("P2001", () -> registerTag(tenant, store, member, register));
        assertSqlState("P2002", () -> createRegister(tenant, store, cashier, "OTHER", "No"));
        assertSqlState("P2001", () -> createRegister(tenant, otherStore, manager, "OTHER", "No"));
        assertSqlState("P2022", () -> createRegister(tenant, store, manager, "A-1", "Otro"));

        String original = registerTag(tenant, store, manager, register);
        changeRegister(tenant, store, manager, register, "RENAME", " Caja central ", original);
        assertSqlState("P2023", () -> changeRegister(tenant, store, manager, register, "RETIRE", "OTHER", original));
        var replay = createRegister(tenant, store, manager, "A-1", "Caja \uD83D\uDCB6");
        assertEquals(false, replay.get("created"));
        assertEquals(register, replay.get("register_id"));
        assertTrue(replay.get("body").toString().contains("Caja central"));

        String renamed = registerTag(tenant, store, manager, register);
        changeRegister(tenant, store, manager, register, "RENAME", "Caja central", renamed);
        changeRegister(tenant, store, manager, register, "RETIRE", "REPLACEMENT", renamed);
        assertSqlState("P2023", () -> changeRegister(tenant, store, manager, register, "RETIRE", "REPLACEMENT", renamed));
        String retired = registerTag(tenant, store, manager, register);
        changeRegister(tenant, store, manager, register, "RETIRE", "REPLACEMENT", retired);
        assertSqlState("P2027", () -> changeRegister(tenant, store, manager, register, "RETIRE", "OTHER", retired));
        assertSqlState("P2026", () -> changeRegister(tenant, store, manager, register, "RENAME", "Nueva", retired));
        assertSqlState("P2022", () -> createRegister(tenant, store, manager, "A-1", "Caja \uD83D\uDCB6"));
        assertSqlState("P2001", () -> registerTag(tenant, store, cashier, register));

        transaction.executeWithoutResult(status -> {
            operationalContext(tenant, store, manager);
            var first = runtime.queryForList("""
                    SELECT body, cursor_revision FROM commerce.list_cash_register_history(?, ?, ?, NULL, 1)
                    """, tenant, store, register);
            assertEquals(2, first.size());
            assertTrue(first.getFirst().get("body").toString().contains("RETIRED"));
            assertFalse(first.getFirst().get("body").toString().contains("REPLACEMENT"));
            assertFalse(first.getFirst().get("body").toString().contains(manager.toString()));
            var next = runtime.queryForList("""
                    SELECT body FROM commerce.list_cash_register_history(?, ?, ?, ?, 1)
                    """, String.class, tenant, store, register, first.getFirst().get("cursor_revision"));
            assertEquals(1, next.size());
            assertTrue(next.getFirst().contains("CREATED"));
        });
        assertSqlState("P2002", () -> cashAudit(tenant, store, manager));
        assertSqlState("P2002", () -> cashAudit(tenant, store, cashier));
        assertEquals(4, cashAudit(tenant, store, admin).size());
        assertTrue(cashAudit(tenant, store, admin).getFirst().contains(manager.toString()));
        assertTrue(cashAudit(tenant, store, admin).getFirst().contains("REPLACEMENT"));
    }

    @Test
    void cashRegisterPaginationUsesScopedIndexesAndBreaksAuditTimestampTies() {
        UUID admin = user();
        UUID tenant = tenant(admin);
        UUID store = operationalStore(tenant, admin);
        UUID secondStore = operationalStore(tenant, admin);
        UUID otherTenant = tenant(admin);
        UUID highVolumeStore = operationalStore(otherTenant, admin);
        for (UUID target : List.of(store, secondStore)) {
            seedCashRegisterPlanRows(tenant, target, admin, 2000);
        }
        seedCashRegisterPlanRows(otherTenant, highVolumeStore, admin, 8000);
        inspector.execute("ANALYZE commerce.store_cash_register, commerce.store_cash_register_audit");
        var inspectorTx = new TransactionTemplate(new DataSourceTransactionManager(inspector.getDataSource()));
        inspectorTx.executeWithoutResult(status -> {
            inspector.execute("SET LOCAL ROLE commerce_cash_register_reader");
            operationalContext(inspector, tenant, store, admin);
            List<String> registerPlan = inspector.queryForList("""
                    EXPLAIN (ANALYZE, BUFFERS) SELECT id, name FROM commerce.store_cash_register
                    WHERE tenant_id = ? AND store_id = ? AND state = 'ACTIVE' ORDER BY id LIMIT 51
                    """, String.class, tenant, store);
            List<String> auditPlan = inspector.queryForList("""
                    EXPLAIN (ANALYZE, BUFFERS) SELECT id, occurred_at, action FROM commerce.store_cash_register_audit
                    WHERE tenant_id = ? AND store_id = ? ORDER BY occurred_at DESC, id DESC LIMIT 51
                    """, String.class, tenant, store);
            assertFalse(registerPlan.isEmpty());
            assertFalse(auditPlan.isEmpty());
            assertEquals(1600L, inspector.queryForObject("""
                    SELECT count(id) FROM commerce.store_cash_register WHERE state = 'ACTIVE'
                    """, Long.class));
            assertEquals(400L, inspector.queryForObject("""
                    SELECT count(id) FROM commerce.store_cash_register WHERE state = 'RETIRED'
                    """, Long.class));
            System.out.println("US-004.2 scoped paging plans under reader/RLS on 12000 registers and 14400 audit events across 2 tenants");
            registerPlan.forEach(System.out::println);
            auditPlan.forEach(System.out::println);
        });

        transaction.executeWithoutResult(status -> {
            operationalContext(tenant, store, admin);
            var first = runtime.queryForList("""
                    SELECT body, cursor_time, cursor_id FROM commerce.list_cash_register_audit(?, ?, NULL, NULL, 1)
                    """, tenant, store);
            assertEquals(2, first.size());
            assertEquals(first.get(0).get("cursor_time"), first.get(1).get("cursor_time"));
            var position = first.getFirst();
            var next = runtime.queryForList("""
                    SELECT cursor_id FROM commerce.list_cash_register_audit(?, ?, ?, ?, 1)
                    """, UUID.class, tenant, store, position.get("cursor_time"), position.get("cursor_id"));
            assertEquals(first.get(1).get("cursor_id"), next.getFirst());
            operationalContext(tenant, secondStore, admin);
            var other = runtime.queryForList("""
                    SELECT body FROM commerce.list_cash_register_audit(?, ?, ?, ?, 1)
                    """, String.class, tenant, secondStore, position.get("cursor_time"), position.get("cursor_id"));
            assertFalse(other.isEmpty());
            assertTrue(other.stream().allMatch(body -> body.contains(secondStore.toString())
                    && !body.contains(store.toString())));
        });
    }

    private static void seedCashRegisterPlanRows(UUID tenant, UUID store, UUID admin, int count) {
        inspector.update("""
                WITH inserted AS (
                  INSERT INTO commerce.store_cash_register
                      (tenant_id, store_id, code, name, original_name, state, retire_reason, revision, created_at, updated_at)
                  SELECT ?, ?, 'PLAN-' || i, 'Caja', 'Caja',
                      CASE WHEN i % 5 = 0 THEN 'RETIRED' ELSE 'ACTIVE' END,
                      CASE WHEN i % 5 = 0 THEN 'OTHER' END,
                      CASE WHEN i % 5 = 0 THEN 2 ELSE 1 END,
                      TIMESTAMPTZ '2026-01-01 00:00:00+00', TIMESTAMPTZ '2026-01-01 00:00:00+00'
                  FROM generate_series(1, ?) AS series(i)
                  RETURNING tenant_id, store_id, id, created_at, state
                )
                INSERT INTO commerce.store_cash_register_audit
                    (tenant_id, store_id, register_id, actor_user_id, revision, occurred_at, action,
                        previous_state, new_state, new_name, reason)
                SELECT tenant_id, store_id, id, ?, e.revision, created_at, e.action,
                    e.previous_state, e.new_state, e.new_name, e.reason
                FROM inserted
                CROSS JOIN (VALUES (1, 'CREATED', NULL, 'ACTIVE', 'Caja', NULL),
                    (2, 'RETIRED', 'ACTIVE', 'RETIRED', NULL, 'OTHER'))
                    AS e(revision, action, previous_state, new_state, new_name, reason)
                WHERE e.revision = 1 OR inserted.state = 'RETIRED'
                """, tenant, store, count, admin);
    }

    @Test
    void cashRegisterChangesRollbackWheneverTheirAuditCannotPersist() {
        UUID admin = user();
        UUID tenant = tenant(admin);
        UUID store = operationalStore(tenant, admin);
        UUID register = (UUID) createRegister(tenant, store, admin, "A", "Original").get("register_id");
        String tag = registerTag(tenant, store, admin, register);
        for (String reject : List.of("CREATED", "RENAMED", "RETIRED")) {
            inspector.execute("""
                    ALTER TABLE commerce.store_cash_register_audit ADD CONSTRAINT test_reject_register_audit
                    CHECK (tenant_id <> '%s'::uuid OR action <> '%s') NOT VALID
                    """.formatted(tenant, reject));
            try {
                if (reject.equals("CREATED")) {
                    assertSqlState("23514", () -> createRegister(tenant, store, admin, "B", "Nueva"));
                } else {
                    String action = reject.equals("RENAMED") ? "RENAME" : "RETIRE";
                    String value = action.equals("RENAME") ? "Nueva" : "REPLACEMENT";
                    assertSqlState("23514", () -> changeRegister(tenant, store, admin, register, action, value, tag));
                }
                assertEquals(tag, registerTag(tenant, store, admin, register));
                assertEquals(1, cashAudit(tenant, store, admin).size());
                assertEquals(1L, inspector.queryForObject("""
                        SELECT count(*) FROM commerce.store_cash_register WHERE tenant_id = ? AND store_id = ?
                        """, Long.class, tenant, store));
            } finally {
                inspector.execute("ALTER TABLE commerce.store_cash_register_audit DROP CONSTRAINT test_reject_register_audit");
            }
        }
    }

    @Test
    void cashRegisterConcurrentWritesMeasureTenantMutexAndPreserveOneChange() throws Exception {
        UUID admin = user();
        UUID tenant = tenant(admin);
        UUID store = operationalStore(tenant, admin);
        var remote = runtimeConnection();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var createWaiter = new CompletableFuture<Integer>();
            var create = transaction.execute(status -> {
                operationalContext(tenant, store, admin);
                assertTrue(runtime.queryForObject("""
                        SELECT created FROM commerce.create_cash_register(?, ?, 'race', 'Caja', NULL)
                        """, Boolean.class, tenant, store));
                var pending = executor.submit(() -> remote.tx().execute(ignored -> {
                    operationalContext(remote.jdbc(), tenant, store, admin);
                    long started = System.nanoTime();
                    createWaiter.complete(remote.jdbc().queryForObject("SELECT pg_backend_pid()", Integer.class));
                    var result = remote.jdbc().queryForMap("""
                            SELECT * FROM commerce.create_cash_register(?, ?, ' RACE ', ' Caja ', NULL)
                            """, tenant, store);
                    return Map.entry(result, TimeUnit.NANOSECONDS.toMicros(System.nanoTime() - started));
                }));
                awaitCashMutex(createWaiter);
                return pending;
            });
            var result = create.get(15, TimeUnit.SECONDS);
            assertEquals(false, result.getKey().get("created"));
            assertTrue(result.getValue() > 0);
            System.out.printf("AG-05 PostgreSQL observed tenant advisory contention, waiting request elapsed %d µs%n",
                    result.getValue());
            UUID register = (UUID) result.getKey().get("register_id");
            assertEquals(1, cashAudit(tenant, store, admin).size());

            String initial = registerTag(tenant, store, admin, register);
            var editWaiter = new CompletableFuture<Integer>();
            var retirement = transaction.execute(status -> {
                operationalContext(tenant, store, admin);
                invokeCashRegisterChange(runtime, tenant, store, register, "RENAME", "Primera", initial);
                var pending = executor.submit(() -> remote.tx().executeWithoutResult(ignored -> {
                    operationalContext(remote.jdbc(), tenant, store, admin);
                    editWaiter.complete(remote.jdbc().queryForObject("SELECT pg_backend_pid()", Integer.class));
                    invokeCashRegisterChange(remote.jdbc(), tenant, store, register, "RETIRE", "OTHER", initial);
                }));
                awaitCashMutex(editWaiter);
                return pending;
            });
            assertWaitingFailure("P2023", retirement);
            assertEquals(2, cashAudit(tenant, store, admin).size());
            assertTrue(cashAudit(tenant, store, admin).getFirst().contains("Primera"));

            var conflictWaiter = new CompletableFuture<Integer>();
            var incompatible = transaction.execute(status -> {
                operationalContext(tenant, store, admin);
                assertTrue(runtime.queryForObject("""
                        SELECT created FROM commerce.create_cash_register(?, ?, 'CLASH', 'Original', NULL)
                        """, Boolean.class, tenant, store));
                var pending = executor.submit(() -> remote.tx().executeWithoutResult(ignored -> {
                    operationalContext(remote.jdbc(), tenant, store, admin);
                    conflictWaiter.complete(remote.jdbc().queryForObject("SELECT pg_backend_pid()", Integer.class));
                    remote.jdbc().queryForMap("""
                            SELECT * FROM commerce.create_cash_register(?, ?, 'CLASH', 'Incompatible', NULL)
                            """, tenant, store);
                }));
                awaitCashMutex(conflictWaiter);
                return pending;
            });
            assertWaitingFailure("P2022", incompatible);
            assertEquals(3, cashAudit(tenant, store, admin).size());

            String renamed = registerTag(tenant, store, admin, register);
            var renameWaiter = new CompletableFuture<Integer>();
            var rename = transaction.execute(status -> {
                operationalContext(tenant, store, admin);
                invokeCashRegisterChange(runtime, tenant, store, register, "RETIRE", "OTHER", renamed);
                var pending = executor.submit(() -> remote.tx().executeWithoutResult(ignored -> {
                    operationalContext(remote.jdbc(), tenant, store, admin);
                    renameWaiter.complete(remote.jdbc().queryForObject("SELECT pg_backend_pid()", Integer.class));
                    invokeCashRegisterChange(remote.jdbc(), tenant, store, register, "RENAME", "Tarde", renamed);
                }));
                awaitCashMutex(renameWaiter);
                return pending;
            });
            assertWaitingFailure("P2023", rename);
            assertEquals(4, cashAudit(tenant, store, admin).size());
            assertTrue(cashAudit(tenant, store, admin).getFirst().contains("RETIRED"));
        }
    }

    private static void awaitCashMutex(CompletableFuture<Integer> waiter) {
        int pid = waiter.orTimeout(5, TimeUnit.SECONDS).join();
        for (int attempt = 0; attempt < 100; attempt++) {
            if (Boolean.TRUE.equals(inspector.queryForObject("""
                    SELECT EXISTS (SELECT 1 FROM pg_locks WHERE pid = ? AND NOT granted AND locktype = 'advisory')
                    """, Boolean.class, pid))) return;
            java.util.concurrent.locks.LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(25));
        }
        fail("Cash register operation never waited for the tenant advisory lock");
    }

    @Test
    void cashRegisterConcurrentRenamesConfirmOneChangeOnSharedRevision() throws Exception {
        UUID admin = user();
        UUID tenant = tenant(admin);
        UUID store = operationalStore(tenant, admin);
        UUID register = (UUID) createRegister(tenant, store, admin, "RENAME-RACE", "Inicial").get("register_id");
        String revision = registerTag(tenant, store, admin, register);
        var remote = runtimeConnection();
        var waiter = new CompletableFuture<Integer>();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var stale = transaction.execute(status -> {
                operationalContext(tenant, store, admin);
                invokeCashRegisterChange(runtime, tenant, store, register, "RENAME", "Confirmada", revision);
                var pending = executor.submit(() -> remote.tx().executeWithoutResult(ignored -> {
                    operationalContext(remote.jdbc(), tenant, store, admin);
                    waiter.complete(remote.jdbc().queryForObject("SELECT pg_backend_pid()", Integer.class));
                    invokeCashRegisterChange(remote.jdbc(), tenant, store, register, "RENAME", "Obsoleta", revision);
                }));
                awaitCashMutex(waiter);
                return pending;
            });
            assertWaitingFailure("P2023", stale);
        }
        var audit = cashAudit(tenant, store, admin);
        assertEquals(2, audit.size());
        assertTrue(audit.getFirst().contains("RENAMED"));
        assertTrue(audit.getFirst().contains("Confirmada"));
        assertFalse(audit.getFirst().contains("Obsoleta"));
        assertEquals("Confirmada", inspector.queryForObject(
                "SELECT name FROM commerce.store_cash_register WHERE tenant_id = ? AND store_id = ? AND id = ?",
                String.class, tenant, store, register));
        assertEquals(2L, inspector.queryForObject(
                "SELECT revision FROM commerce.store_cash_register WHERE tenant_id = ? AND store_id = ? AND id = ?",
                Long.class, tenant, store, register));
    }

    @Test
    void cashRegisterAssignmentRevocationAndWritesFollowBothConfirmationOrders() throws Exception {
        UUID admin = user();
        UUID manager = user();
        UUID tenant = tenant(admin);
        UUID store = operationalStore(tenant, admin);
        UUID sibling = operationalStore(tenant, admin);
        assign(transaction, runtime, tenant, admin, manager, "MEMBER");
        for (UUID target : List.of(store, sibling)) {
            operationalChange(tenant, target, admin, manager, operationalEtag(tenant, target, admin, manager),
                    "ASSIGN", "RESPONSABLE_SUCURSAL", null);
        }
        UUID register = (UUID) createRegister(tenant, store, admin, "A", "Original").get("register_id");
        String managerTag = registerTag(tenant, store, manager, register);
        var remote = runtimeConnection();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            String assignmentTag = operationalEtag(tenant, store, admin, manager);
            var writerWaiter = new CompletableFuture<Integer>();
            var denied = transaction.execute(status -> {
                operationalContext(tenant, store, admin);
                invokeOperationalChange(runtime, tenant, store, manager, assignmentTag, "REVOKE", null, "SECURITY");
                var pending = executor.submit(() -> remote.tx().executeWithoutResult(ignored -> {
                    operationalContext(remote.jdbc(), tenant, store, manager);
                    writerWaiter.complete(remote.jdbc().queryForObject("SELECT pg_backend_pid()", Integer.class));
                    invokeCashRegisterChange(remote.jdbc(), tenant, store, register, "RENAME", "Denegada", managerTag);
                }));
                awaitCashMutex(writerWaiter);
                return pending;
            });
            assertWaitingFailure("P2001", denied);
            assertEquals(1, cashAudit(tenant, store, admin).size());
            assertTrue(createRegister(tenant, sibling, manager, "A", "Otra").containsKey("register_id"));

            operationalChange(tenant, store, admin, manager, operationalEtag(tenant, store, admin, manager),
                    "ASSIGN", "RESPONSABLE_SUCURSAL", null);
            assertSqlState("P2023", () ->
                    changeRegister(tenant, store, manager, register, "RENAME", "Obsoleta", managerTag));
            String refreshed = registerTag(tenant, store, manager, register);
            String revokeTag = operationalEtag(tenant, store, admin, manager);
            var revokeWaiter = new CompletableFuture<Integer>();
            var revoke = transaction.execute(status -> {
                operationalContext(tenant, store, manager);
                invokeCashRegisterChange(runtime, tenant, store, register, "RENAME", "Confirmada", refreshed);
                var pending = executor.submit(() -> remote.tx().executeWithoutResult(ignored -> {
                    operationalContext(remote.jdbc(), tenant, store, admin);
                    revokeWaiter.complete(remote.jdbc().queryForObject("SELECT pg_backend_pid()", Integer.class));
                    invokeOperationalChange(remote.jdbc(), tenant, store, manager, revokeTag, "REVOKE", null, "SECURITY");
                }));
                awaitCashMutex(revokeWaiter);
                return pending;
            });
            revoke.get(15, TimeUnit.SECONDS);
        }
        assertSqlState("P2001", () -> registerTag(tenant, store, manager, register));
        assertEquals(2, cashAudit(tenant, store, admin).size());
        assertTrue(cashAudit(tenant, store, admin).getFirst().contains(manager.toString()));
    }

    @Test
    void cashRegisterWriteSerializesWithMembershipAndGlobalIdentityTransitions() throws Exception {
        for (String transition : List.of("DEMOTION", "REVOCATION", "SUSPENSION")) {
            for (boolean lossFirst : List.of(true, false)) {
                assertCashRegisterAccessTransition(transition, lossFirst);
            }
        }
    }

    private static void assertCashRegisterAccessTransition(String transition, boolean lossFirst) throws Exception {
        UUID admin = user();
        UUID actor = user();
        UUID tenant = tenant(admin);
        UUID store = operationalStore(tenant, admin);
        if (transition.equals("DEMOTION")) {
            assign(transaction, runtime, tenant, admin, actor, "ADMIN");
        } else {
            assign(transaction, runtime, tenant, admin, actor, "MEMBER");
            operationalChange(tenant, store, admin, actor, operationalEtag(tenant, store, admin, actor),
                    "ASSIGN", "RESPONSABLE_SUCURSAL", null);
        }
        UUID register = (UUID) createRegister(tenant, store, admin, "A", "Original").get("register_id");
        String actorTag = registerTag(tenant, store, actor, register);
        String rejection = transition.equals("SUSPENSION") ? "P2010" : "P2001";
        var remote = runtimeConnection();
        var operatorTx = new TransactionTemplate(new DataSourceTransactionManager(operator.getDataSource()));
        var transitionConnection = transition.equals("SUSPENSION")
                ? new RuntimeConnection(operator, operatorTx) : remote;
        var waiter = new CompletableFuture<Integer>();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            if (lossFirst) {
                var pending = transitionConnection.tx().execute(status -> {
                    applyCashRegisterAccessTransition(transitionConnection.jdbc(), tenant, admin, actor, transition);
                    var write = executor.submit(() -> transaction.executeWithoutResult(ignored -> {
                        operationalContext(tenant, store, actor);
                        waiter.complete(runtime.queryForObject("SELECT pg_backend_pid()", Integer.class));
                        invokeCashRegisterChange(runtime, tenant, store, register, "RENAME", "Nueva", actorTag);
                    }));
                    awaitLock(waiter);
                    return write;
                });
                assertWaitingFailure(rejection, pending);
            } else {
                var pending = transaction.execute(status -> {
                    operationalContext(tenant, store, actor);
                    invokeCashRegisterChange(runtime, tenant, store, register, "RENAME", "Nueva", actorTag);
                    var revoke = executor.submit(() -> transitionConnection.tx().executeWithoutResult(ignored -> {
                        waiter.complete(transitionConnection.jdbc().queryForObject("SELECT pg_backend_pid()", Integer.class));
                        applyCashRegisterAccessTransition(transitionConnection.jdbc(), tenant, admin, actor, transition);
                    }));
                    awaitLock(waiter);
                    return revoke;
                });
                pending.get(15, TimeUnit.SECONDS);
            }
        }
        assertSqlState(rejection, () -> registerTag(tenant, store, actor, register));
        var audit = cashAudit(tenant, store, admin);
        assertEquals(lossFirst ? 1 : 2, audit.size(), transition);
        if (!lossFirst) {
            assertTrue(audit.getFirst().contains(actor.toString()));
            assertTrue(audit.getFirst().contains("Nueva"));
        }
    }

    @Test
    void posDatabaseConsumesProofAtomicallyAndProtectsV7CashMutation() {
        PosScope scope = posScope();
        UUID register = (UUID) createRegister(scope.tenant(), scope.store(), scope.actor(), "POS", "Caja POS").get("register_id");
        JsonNode enrollment = posIssueEnrollment(scope, UUID.randomUUID(), posFixtureKey());
        ObjectNode begin = posProof("ENROLL", enrollment);
        UUID terminal = UUID.fromString(pos(scope, "APPLY", begin).get("id").asText());
        JsonNode authorize = pos(scope, "ISSUE", posIssue("AUTHORIZE")
                .put("terminalId", terminal.toString()).put("cashRegisterId", register.toString()));
        ObjectNode mutation = posProof("AUTHORIZE", authorize).put("cashRegisterId", register.toString());

        // Fail at the audit insert after changing the terminal. Roll back the temporary test
        // constraint in the same synthetic transaction so retry can use the original challenge.
        var inspectorTx = new TransactionTemplate(new DataSourceTransactionManager(inspector.getDataSource()));
        assertSqlState("23514", () -> inspectorTx.executeWithoutResult(status -> {
            inspector.execute("ALTER TABLE commerce.pos_audit_event ADD CONSTRAINT pos_test_audit_failure "
                    + "CHECK (terminal_id <> '" + terminal + "'::uuid) NOT VALID");
            inspector.execute("SET LOCAL ROLE commerce_app");
            invokePos(inspector, scope, "APPLY", mutation);
        }));
        assertEquals("PENDING", inspector.queryForObject("SELECT state FROM commerce.pos_terminal WHERE id = ?",
                String.class, terminal));
        assertEquals(1L, posAuditCount(terminal));
        assertEquals(204, pos(scope, "APPLY", mutation).get("status").asInt());
        assertSqlState("P2086", () -> pos(scope, "APPLY", mutation));
        assertEquals(2L, posAuditCount(terminal));

        String tag = registerTag(scope.tenant(), scope.store(), scope.actor(), register);
        assertSqlState("P2025", () -> changeRegister(scope.tenant(), scope.store(), scope.actor(),
                register, "RETIRE", "OTHER", null));
        assertSqlState("P2028", () -> changeRegister(scope.tenant(), scope.store(), scope.actor(),
                register, "RETIRE", "OTHER", tag));
        assertEquals(1, cashAudit(scope.tenant(), scope.store(), scope.actor()).size());

        JsonNode check = pos(scope, "ISSUE", posIssue("CHECK").put("terminalId", terminal.toString()));
        assertEquals(204, pos(scope, "APPLY", posProof("CHECK", check)).get("status").asInt());
        assertSqlState("P2084", () -> pos(scope, "APPLY", posProof("CHECK", check)));
        assertEquals(204, pos(scope, "APPLY", JSON.createObjectNode().put("action", "REVOKE")
                .put("terminalId", terminal.toString()).put("reason", "COMPROMISED")).get("status").asInt());
        assertSqlState("P2084", () -> pos(scope, "ISSUE", posIssue("CHECK").put("terminalId", terminal.toString())));
        changeRegister(scope.tenant(), scope.store(), scope.actor(), register, "RETIRE", "OTHER", tag);

        assertSqlState("42501", () -> runtime.queryForObject("SELECT count(*) FROM commerce.pos_terminal", Long.class));
        assertSqlState("42501", () -> runtime.execute("SET ROLE commerce_pos_writer"));
        assertSqlState("42501", () -> runtime.queryForObject("SELECT commerce.pos_installation_get(?)::text",
                String.class, UUID.randomUUID()));
        assertEquals(4L, inspector.queryForObject("""
                SELECT count(*) FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
                WHERE n.nspname = 'commerce' AND c.relname IN
                    ('pos_terminal', 'pos_audit_event', 'pos_enrollment_intent', 'pos_challenge')
                    AND c.relrowsecurity AND c.relforcerowsecurity
                """, Long.class));
        assertNull(runtime.queryForObject("SELECT nullif(current_setting('commerce.actor_id', true), '')", String.class));
    }


    @Test
    void posOfflineRejectsExtraSqlFieldsAndSerializesTwoGrants() throws Exception {
        PosScope scope = posScope();
        UUID register = (UUID) createRegister(scope.tenant(), scope.store(), scope.actor(), "OFFLINE", "Caja POS").get("register_id");
        String first = pos(scope, "APPLY", posProof("ENROLL",
                posIssueEnrollment(scope, UUID.randomUUID(), posFixtureKey()))).required("id").asText();
        String second = pos(scope, "APPLY", posProof("ENROLL",
                posIssueEnrollment(scope, UUID.randomUUID(), posFixtureKey()))).required("id").asText();
        pos(scope, "APPLY", posAuthorization(scope, first, register));
        pos(scope, "APPLY", posAuthorization(scope, second, register));
        JsonNode challenge = pos(scope, "ISSUE", posIssue("CHECK").put("terminalId", first));
        String challengeId = challenge.required("context").required("challengeId").asText();
        ObjectNode grantFirst = JSON.createObjectNode().put("action", "OFFLINE_GRANT").put("terminalId", first);
        ObjectNode grantSecond = JSON.createObjectNode().put("action", "OFFLINE_GRANT").put("terminalId", second);
        for (String op : List.of("PREPARE", "APPLY")) {
            for (String field : List.of("challengeId", "intentId", "cashRegisterId", "reason", "nonce", "other")) {
                assertSqlState("P2080", () -> pos(scope, op, grantFirst.deepCopy().putNull(field)));
            }
            assertSqlState("P2080", () -> pos(scope, op, grantFirst.deepCopy().put("challengeId", challengeId)));
            assertSqlState("P2080", () -> pos(scope, op, grantFirst.deepCopy().put("terminalId", "not-uuid")));
            assertSqlState("P2080", () -> pos(scope, op, grantFirst.deepCopy().putNull("terminalId")));
        }
        assertEquals(2L, posAuditCount(UUID.fromString(first)));
        assertNull(inspector.queryForObject("SELECT consumed_at FROM commerce.pos_challenge WHERE id = ?::uuid",
                java.sql.Timestamp.class, challengeId));
        assertEquals(204, pos(scope, "APPLY", posProof("CHECK", challenge)).required("status").asInt());
        var remote = runtimeConnection();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var waiter = new CompletableFuture<Integer>();
            var blocked = transaction.execute(status -> {
                assertEquals(204, invokePos(runtime, scope, "APPLY", grantFirst).required("status").asInt());
                var pending = executor.submit(() -> remote.tx().execute(ignored -> {
                    waiter.complete(remote.jdbc().queryForObject("SELECT pg_backend_pid()", Integer.class));
                    return invokePos(remote.jdbc(), scope, "APPLY", grantSecond);
                }));
                awaitPosLock(waiter, "advisory");
                return pending;
            });
            assertWaitingFailure("P2087", blocked);
        }
        assertEquals(1L, inspector.queryForObject("""
                SELECT count(*) FROM commerce.pos_terminal WHERE tenant_id = ? AND store_id = ? AND offline_designated
                """, Long.class, scope.tenant(), scope.store()));
        assertEquals(3L, posAuditCount(UUID.fromString(first)));
        assertEquals(2L, posAuditCount(UUID.fromString(second)));
        assertSqlState("P2087", () -> pos(scope, "APPLY", grantSecond.deepCopy().put("action", "OFFLINE_WITHDRAW")));
        assertEquals(204, pos(scope, "APPLY", grantFirst.deepCopy().put("action", "OFFLINE_WITHDRAW")).required("status").asInt());
        assertEquals(204, pos(scope, "APPLY", grantSecond).required("status").asInt());

        // A distinct branch of the same tenant and another tenant have their own slot.
        PosScope sibling = new PosScope(scope.actor(), scope.tenant(),
                operationalStore(scope.tenant(), scope.actor()), scope.sessionId(), scope.deadline());
        PosScope foreign = posScope();
        for (PosScope independent : List.of(sibling, foreign)) {
            UUID box = (UUID) createRegister(independent.tenant(), independent.store(),
                    independent.actor(), "OTHER", "Caja independiente").get("register_id");
            String terminal = pos(independent, "APPLY", posProof("ENROLL",
                    posIssueEnrollment(independent, UUID.randomUUID(), posFixtureKey()))).required("id").asText();
            pos(independent, "APPLY", posAuthorization(independent, terminal, box));
            assertEquals(204, pos(independent, "APPLY", JSON.createObjectNode()
                    .put("action", "OFFLINE_GRANT").put("terminalId", terminal)).required("status").asInt());
            assertSqlState("P2084", () -> pos(independent, "PREPARE", grantSecond));
        }
        assertTrue(pos(scope, "DETAIL", JSON.createObjectNode().put("terminalId", second))
                .required("terminal").required("offlineDesignated").asBoolean());

        UUID member = user();
        assign(transaction, runtime, scope.tenant(), scope.actor(), member, "MEMBER");
        operationalChange(scope.tenant(), scope.store(), scope.actor(), member,
                operationalEtag(scope.tenant(), scope.store(), scope.actor(), member),
                "ASSIGN", "RESPONSABLE_SUCURSAL", null);
        String memberSession = UUID.randomUUID().toString();
        long now = System.currentTimeMillis();
        inspector.update("""
                INSERT INTO commerce.spring_session(primary_id, session_id, creation_time, last_access_time,
                    max_inactive_interval, expiry_time, principal_name)
                VALUES (?, ?, ?, ?, 1800, ?, ?)
                """, UUID.randomUUID().toString(), memberSession, now, now, now + 1_800_000, member.toString());
        PosScope manager = new PosScope(member, scope.tenant(), scope.store(), memberSession, now + 1_800_000);
        for (String operation : List.of("PREPARE", "APPLY")) {
            assertSqlState("P2083", () -> pos(manager, operation, grantSecond));
            assertSqlState("P2083", () -> pos(manager, operation, grantSecond.deepCopy().put("action", "OFFLINE_WITHDRAW")));
        }
        assertEquals(3L, posAuditCount(UUID.fromString(second)));
        // An expired absolute deadline cannot pass the new command guard.
        PosScope expired = new PosScope(scope.actor(), scope.tenant(), scope.store(), scope.sessionId(), now - 1);
        assertSqlState("P2081", () -> pos(expired, "APPLY", grantSecond.deepCopy().put("action", "OFFLINE_WITHDRAW")));
        assertEquals(3L, posAuditCount(UUID.fromString(second)));
    }

    @Test
    void posOfflineMutationSerializesWithAuthorityAndSessionLoss() throws Exception {
        for (String transition : List.of("DEMOTION", "REVOCATION", "SUSPENSION", "LOGOUT")) {
            for (boolean lossFirst : List.of(true, false)) {
                PosScope scope = posScope();
                UUID admin = user();
                assign(transaction, runtime, scope.tenant(), scope.actor(), admin, "ADMIN");
                UUID register = (UUID) createRegister(scope.tenant(), scope.store(), scope.actor(),
                        "RACE", "Caja POS").get("register_id");
                String terminal = pos(scope, "APPLY", posProof("ENROLL",
                        posIssueEnrollment(scope, UUID.randomUUID(), posFixtureKey()))).required("id").asText();
                pos(scope, "APPLY", posAuthorization(scope, terminal, register));
                ObjectNode grant = JSON.createObjectNode().put("action", "OFFLINE_GRANT").put("terminalId", terminal);
                var remote = runtimeConnection();
                var loss = transition.equals("SUSPENSION")
                        ? new RuntimeConnection(operator, new TransactionTemplate(new DataSourceTransactionManager(operator.getDataSource())))
                        : remote;
                Runnable changeAuthority = () -> {
                    if (transition.equals("LOGOUT")) {
                        deleteFixtureSession(loss.jdbc(), scope);
                    } else {
                        applyCashRegisterAccessTransition(loss.jdbc(), scope.tenant(), admin, scope.actor(), transition);
                    }
                };
                var waiter = new CompletableFuture<Integer>();
                try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
                    if (lossFirst) {
                        var pending = loss.tx().execute(status -> {
                            changeAuthority.run();
                            var blocked = executor.submit(() -> transaction.executeWithoutResult(ignored -> {
                                waiter.complete(runtime.queryForObject("SELECT pg_backend_pid()", Integer.class));
                                invokePos(runtime, scope, "APPLY", grant);
                            }));
                            awaitLock(waiter);
                            return blocked;
                        });
                        assertOfflineAuthorityFailure(transition, pending);
                    } else {
                        var pending = transaction.execute(status -> {
                            assertEquals(204, invokePos(runtime, scope, "APPLY", grant).required("status").asInt());
                            var blocked = executor.submit(() -> loss.tx().executeWithoutResult(ignored -> {
                                waiter.complete(loss.jdbc().queryForObject("SELECT pg_backend_pid()", Integer.class));
                                changeAuthority.run();
                            }));
                            awaitLock(waiter);
                            return blocked;
                        });
                        pending.get(15, TimeUnit.SECONDS);
                    }
                    var denied = executor.submit(() -> pos(scope, "APPLY",
                            grant.deepCopy().put("action", "OFFLINE_WITHDRAW")));
                    assertOfflineAuthorityFailure(transition, denied);
                }
                var row = inspector.queryForMap("""
                        SELECT state, offline_designated, revision FROM commerce.pos_terminal WHERE id = ?::uuid
                        """, terminal);
                assertEquals("AUTHORIZED", row.get("state"));
                assertEquals(!lossFirst, row.get("offline_designated"));
                assertEquals(lossFirst ? 2L : 3L, ((Number) row.get("revision")).longValue());
                assertEquals(lossFirst ? 2L : 3L, posAuditCount(UUID.fromString(terminal)));
            }
        }
    }

    private static void assertOfflineAuthorityFailure(String transition, java.util.concurrent.Future<?> operation) {
        var failure = assertThrows(java.util.concurrent.ExecutionException.class,
                () -> operation.get(15, TimeUnit.SECONDS));
        var databaseFailure = assertInstanceOf(DataAccessException.class, failure.getCause());
        String state = ((java.sql.SQLException) databaseFailure.getMostSpecificCause()).getSQLState();
        switch (transition) {
            case "LOGOUT" -> assertEquals("P2081", state);
            case "SUSPENSION" -> assertTrue(List.of("P2081", "P2010").contains(state), state);
            default -> assertTrue(List.of("P2083", "P2084").contains(state), state);
        }
    }

    @Test
    void posOfflineRejectsPreissuedRelinkAtDirectApplyWithoutConsumingChallenge() {
        PosScope scope = posScope();
        UUID first = (UUID) createRegister(scope.tenant(), scope.store(), scope.actor(), "FIRST", "Caja inicial").get("register_id");
        UUID second = (UUID) createRegister(scope.tenant(), scope.store(), scope.actor(), "SECOND", "Caja alternativa").get("register_id");
        String terminal = pos(scope, "APPLY", posProof("ENROLL",
                posIssueEnrollment(scope, UUID.randomUUID(), posFixtureKey()))).required("id").asText();
        pos(scope, "APPLY", posAuthorization(scope, terminal, first));
        ObjectNode relink = posAuthorization(scope, terminal, second);
        String challenge = relink.required("challengeId").asText();
        pos(scope, "APPLY", JSON.createObjectNode().put("action", "OFFLINE_GRANT").put("terminalId", terminal));
        assertSqlState("P2086", () -> pos(scope, "APPLY", relink));
        assertNull(inspector.queryForObject("SELECT consumed_at FROM commerce.pos_challenge WHERE id = ?::uuid",
                java.sql.Timestamp.class, challenge));
        var row = inspector.queryForMap(
                "SELECT cash_register_id, offline_designated, revision FROM commerce.pos_terminal WHERE id = ?::uuid", terminal);
        assertEquals(first, row.get("cash_register_id"));
        assertEquals(true, row.get("offline_designated"));
        assertEquals(3L, ((Number) row.get("revision")).longValue());
        assertEquals(3L, posAuditCount(UUID.fromString(terminal)));
    }

    @Test
    void posOfflineExpiryWhileWaitingAndMalformedIntentDoNotMutate() throws Exception {
        PosScope scope = posScope();
        UUID register = (UUID) createRegister(scope.tenant(), scope.store(), scope.actor(),
                "EXPIRY", "Caja POS").get("register_id");
        String terminal = pos(scope, "APPLY", posProof("ENROLL",
                posIssueEnrollment(scope, UUID.randomUUID(), posFixtureKey()))).required("id").asText();
        pos(scope, "APPLY", posAuthorization(scope, terminal, register));
        ObjectNode grant = JSON.createObjectNode().put("action", "OFFLINE_GRANT").put("terminalId", terminal);
        JsonNode enrollment = posIssueEnrollment(scope, UUID.randomUUID(), posFixtureKey());
        String challengeId = enrollment.required("context").required("challengeId").asText();
        String intentId = enrollment.required("context").required("intentId").asText();
        String initialIntent = inspector.queryForObject("SELECT to_jsonb(i)::text FROM commerce.pos_enrollment_intent i WHERE id = ?::uuid",
                String.class, intentId);
        for (String op : List.of("PREPARE", "APPLY")) {
            assertSqlState("P2080", () -> pos(scope, op, grant.deepCopy().put("intentId", intentId)));
            assertSqlState("P2080", () -> pos(scope, op, grant.deepCopy().put("challengeId", challengeId).put("intentId", intentId)));
        }
        assertEquals(initialIntent, inspector.queryForObject(
                "SELECT to_jsonb(i)::text FROM commerce.pos_enrollment_intent i WHERE id = ?::uuid", String.class, intentId));
        assertNull(inspector.queryForObject("SELECT consumed_at FROM commerce.pos_challenge WHERE id = ?::uuid",
                java.sql.Timestamp.class, challengeId));
        var remote = runtimeConnection();
        var waiter = new CompletableFuture<Integer>();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var pending = transaction.execute(status -> {
                runtime.queryForList("SELECT pg_advisory_xact_lock(hashtextextended(?::text, 485631))", scope.tenant().toString());
                var blocked = executor.submit(() -> remote.tx().executeWithoutResult(ignored -> {
                    waiter.complete(remote.jdbc().queryForObject("SELECT pg_backend_pid()", Integer.class));
                    invokePos(remote.jdbc(), scope, "APPLY", grant);
                }));
                awaitPosLock(waiter, "advisory");
                inspector.update("""
                        UPDATE commerce.spring_session
                        SET expiry_time = floor(extract(epoch FROM clock_timestamp()) * 1000)::bigint - 1
                        WHERE session_id = ?
                        """, scope.sessionId());
                return blocked;
            });
            assertWaitingFailure("P2081", pending);
        }
        var row = inspector.queryForMap(
                "SELECT offline_designated, revision FROM commerce.pos_terminal WHERE id = ?::uuid", terminal);
        assertEquals(false, row.get("offline_designated"));
        assertEquals(2L, ((Number) row.get("revision")).longValue());
        assertEquals(2L, posAuditCount(UUID.fromString(terminal)));
    }

    @Test
    void posEnrollmentSerializesAnInstallationAcrossTenantsAndEquivalentIntents() throws Exception {
        PosScope first = posScope();
        PosScope second = posScope();
        UUID installation = UUID.randomUUID();
        String key = posFixtureKey();
        ObjectNode origin = posProof("ENROLL", posIssueEnrollment(first, installation, key));
        ObjectNode equivalent = posProof("ENROLL", posIssueEnrollment(first, installation, key));
        ObjectNode conflict = posProof("ENROLL", posIssueEnrollment(second, installation, key));

        var remote = runtimeConnection();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var waiter = new CompletableFuture<Integer>();
            var signup = transaction.execute(status -> {
                JsonNode confirmed = invokePos(runtime, first, "APPLY", origin);
                assertEquals(201, confirmed.get("status").asInt());
                var pending = executor.submit(() -> remote.tx().execute(ignored -> {
                    waiter.complete(remote.jdbc().queryForObject("SELECT pg_backend_pid()", Integer.class));
                    return invokePos(remote.jdbc(), second, "APPLY", conflict);
                }));
                awaitPosLock(waiter, "advisory");
                return Map.entry(confirmed, pending);
            });
            assertWaitingFailure("P2085", signup.getValue());
            UUID terminal = UUID.fromString(signup.getKey().get("id").asText());
            JsonNode repeated = pos(first, "APPLY", equivalent);
            assertEquals(200, repeated.get("status").asInt());
            assertEquals(terminal.toString(), repeated.get("id").asText());
            assertEquals(1L, posAuditCount(terminal));
            assertSqlState("P2084", () -> pos(second, "DETAIL", JSON.createObjectNode()
                    .put("terminalId", terminal.toString())));
        }
    }

    @Test
    void posReservesSamePublicKeyAcrossDifferentInstallationTransactions() throws Exception {
        PosScope first = posScope();
        PosScope second = posScope();
        String sameKey = posFixtureKey();
        ObjectNode winner = posProof("ENROLL", posIssueEnrollment(first, UUID.randomUUID(), sameKey));
        ObjectNode loser = posProof("ENROLL", posIssueEnrollment(second, UUID.randomUUID(), sameKey));
        var remote = runtimeConnection();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var waiter = new CompletableFuture<Integer>();
            var blocked = transaction.execute(status -> {
                assertEquals(201, invokePos(runtime, first, "APPLY", winner).get("status").asInt());
                var pending = executor.submit(() -> remote.tx().execute(ignored -> {
                    waiter.complete(remote.jdbc().queryForObject("SELECT pg_backend_pid()", Integer.class));
                    return invokePos(remote.jdbc(), second, "APPLY", loser);
                }));
                awaitPosLock(waiter, "transactionid");
                return pending;
            });
            assertWaitingFailure("P2085", blocked);
        }
        assertEquals(1L, inspector.queryForObject("""
                SELECT count(*) FROM commerce.pos_installation_key WHERE public_key = ?
                """, Long.class, Base64.getUrlDecoder().decode(sameKey)));
    }

    @Test
    void posAuthorizationAndReassignmentSerializeAgainstCashRetirementInBothOrders() throws Exception {
        PosScope scope = posScope();
        var remote = runtimeConnection();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (boolean reassign : List.of(false, true)) {
                for (boolean posFirst : List.of(true, false)) {
                    checkPosCashRace(scope, remote, executor, reassign, posFirst);
                }
            }
        }
    }

    private static void checkPosCashRace(PosScope scope, RuntimeConnection remote,
                                         java.util.concurrent.ExecutorService executor,
                                         boolean reassign, boolean posFirst) throws Exception {
        UUID register = (UUID) createRegister(scope.tenant(), scope.store(), scope.actor(),
                "RACE" + reassign + posFirst, "Caja POS").get("register_id");
        JsonNode enrollment = posIssueEnrollment(scope, UUID.randomUUID(), posFixtureKey());
        String terminal = pos(scope, "APPLY", posProof("ENROLL", enrollment)).get("id").asText();
        UUID original = reassign ? (UUID) createRegister(scope.tenant(), scope.store(), scope.actor(),
                "ORIG" + posFirst, "Caja previa").get("register_id") : null;
        if (reassign) {
            assertEquals(204, pos(scope, "APPLY", posAuthorization(scope, terminal, original)).path("status").asInt());
        }
        ObjectNode authorization = posAuthorization(scope, terminal, register);
        String tag = registerTag(scope.tenant(), scope.store(), scope.actor(), register);
        var waiter = new CompletableFuture<Integer>();
        var blocked = transaction.execute(status -> {
            if (posFirst) {
                assertEquals(204, invokePos(runtime, scope, "APPLY", authorization).path("status").asInt());
            } else {
                operationalContext(scope.tenant(), scope.store(), scope.actor());
                invokeCashRegisterChange(runtime, scope.tenant(), scope.store(), register, "RETIRE", "OTHER", tag);
            }
            var pending = executor.submit(() -> remote.tx().executeWithoutResult(ignored -> {
                operationalContext(remote.jdbc(), scope.tenant(), scope.store(), scope.actor());
                waiter.complete(remote.jdbc().queryForObject("SELECT pg_backend_pid()", Integer.class));
                if (posFirst) {
                    invokeCashRegisterChange(remote.jdbc(), scope.tenant(), scope.store(), register, "RETIRE", "OTHER", tag);
                } else {
                    invokePos(remote.jdbc(), scope, "APPLY", authorization);
                }
            }));
            awaitPosLock(waiter, "advisory");
            return pending;
        });
        assertWaitingFailure(posFirst ? "P2028" : "P2087", blocked);
        assertEquals(posFirst || reassign ? "AUTHORIZED" : "PENDING", inspector.queryForObject(
                "SELECT state FROM commerce.pos_terminal WHERE id = ?", String.class, UUID.fromString(terminal)));
        assertEquals(posFirst ? register : original, inspector.queryForObject(
                "SELECT cash_register_id FROM commerce.pos_terminal WHERE id = ?", UUID.class, UUID.fromString(terminal)));
        assertEquals(posFirst ? "ACTIVE" : "RETIRED", inspector.queryForObject(
                "SELECT state FROM commerce.store_cash_register WHERE id = ?", String.class, register));
    }

    private static ObjectNode posAuthorization(PosScope scope, String terminal, UUID register) {
        return posProof("AUTHORIZE", pos(scope, "ISSUE", posIssue("AUTHORIZE")
                .put("terminalId", terminal).put("cashRegisterId", register.toString())))
                .put("cashRegisterId", register.toString());
    }

    @Test
    void posRevocationReasonControlsReenrollmentAndTransfer() {
        PosScope origin = posScope();
        PosScope destination = posScope();
        UUID installation = UUID.randomUUID();
        String key = posFixtureKey();
        String first = pos(origin, "APPLY", posProof("ENROLL", posIssueEnrollment(origin, installation, key)))
                .get("id").asText();

        posRevoke(origin, first, "RETIRED");
        assertSqlState("P2085", () -> pos(destination, "APPLY",
                posProof("ENROLL", posIssueEnrollment(destination, installation, key))));
        String again = pos(origin, "APPLY", posProof("ENROLL", posIssueEnrollment(origin, installation, key)))
                .get("id").asText();
        assertNotEquals(first, again);
        posRevoke(origin, again, "OTHER");
        String transferSource = pos(origin, "APPLY", posProof("ENROLL", posIssueEnrollment(origin, installation, key)))
                .get("id").asText();
        posRevoke(origin, transferSource, "TRANSFER");
        assertSqlState("P2085", () -> pos(origin, "APPLY",
                posProof("ENROLL", posIssueEnrollment(origin, installation, key))));
        String transferred = pos(destination, "APPLY",
                posProof("ENROLL", posIssueEnrollment(destination, installation, key))).get("id").asText();
        assertNotEquals(transferSource, transferred);
        assertEquals("REVOKED", pos(origin, "DETAIL", JSON.createObjectNode().put("terminalId", transferSource))
                .path("terminal").path("state").asText());
        posRevoke(destination, transferred, "LOST");
        assertSqlState("P2085", () -> pos(destination, "APPLY",
                posProof("ENROLL", posIssueEnrollment(destination, installation, key))));
    }

    @Test
    void posSessionGuardSerializesLogoutInBothOrdersAndChecksOwnerAndDeadline() throws Exception {
        var remote = runtimeConnection();
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (boolean posFirst : List.of(true, false)) {
                PosScope scope = posScope();
                String terminal = pos(scope, "APPLY", posProof("ENROLL",
                        posIssueEnrollment(scope, UUID.randomUUID(), posFixtureKey()))).get("id").asText();
                ObjectNode detail = JSON.createObjectNode().put("terminalId", terminal);
                var waiter = new CompletableFuture<Integer>();
                var pending = transaction.execute(status -> {
                    if (posFirst) {
                        invokePos(runtime, scope, "DETAIL", detail);
                    } else {
                        deleteFixtureSession(runtime, scope);
                    }
                    var blocked = executor.submit(() -> remote.tx().executeWithoutResult(ignored -> {
                        waiter.complete(remote.jdbc().queryForObject("SELECT pg_backend_pid()", Integer.class));
                        if (posFirst) {
                            deleteFixtureSession(remote.jdbc(), scope);
                        } else {
                            invokePos(remote.jdbc(), scope, "DETAIL", detail);
                        }
                    }));
                    awaitPosLock(waiter, "transactionid");
                    return blocked;
                });
                if (posFirst) {
                    pending.get(10, TimeUnit.SECONDS);
                } else {
                    assertWaitingFailure("P2081", pending);
                }
                assertSqlState("P2081", () -> pos(scope, "DETAIL", detail));
            }

            PosScope scope = posScope();
            PosScope wrong = new PosScope(user(), scope.tenant(), scope.store(), scope.sessionId(), scope.deadline());
            assertSqlState("P2081", () -> pos(wrong, "ACCESS", JSON.createObjectNode().put("mode", "READ")));
            String terminal = pos(scope, "APPLY", posProof("ENROLL",
                    posIssueEnrollment(scope, UUID.randomUUID(), posFixtureKey()))).get("id").asText();
            ObjectNode detail = JSON.createObjectNode().put("terminalId", terminal);
            var waiter = new CompletableFuture<Integer>();
            var expiring = new PosScope(scope.actor(), scope.tenant(), scope.store(), scope.sessionId(),
                    System.currentTimeMillis() + 2500);
            var pending = transaction.execute(status -> {
                runtime.update("UPDATE commerce.spring_session SET expiry_time = expiry_time WHERE session_id = ?",
                        scope.sessionId());
                var blocked = executor.submit(() -> remote.tx().executeWithoutResult(ignored -> {
                    waiter.complete(remote.jdbc().queryForObject("SELECT pg_backend_pid()", Integer.class));
                    invokePos(remote.jdbc(), expiring, "DETAIL", detail);
                }));
                awaitPosLock(waiter, "transactionid");
                try {
                    Thread.sleep(java.time.Duration.ofMillis(Math.max(0, expiring.deadline() - System.currentTimeMillis() + 30)));
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                    fail(error);
                }
                return blocked;
            });
            assertWaitingFailure("P2081", pending);
        }
    }

    private static void deleteFixtureSession(JdbcTemplate jdbc, PosScope scope) {
        assertEquals(1, jdbc.update("DELETE FROM commerce.spring_session WHERE session_id = ?", scope.sessionId()));
    }

    private static void posRevoke(PosScope scope, String terminal, String reason) {
        assertEquals(204, pos(scope, "APPLY", JSON.createObjectNode().put("action", "REVOKE")
                .put("terminalId", terminal).put("reason", reason)).get("status").asInt());
    }


    private static void awaitPosLock(CompletableFuture<Integer> waiter, String event) {
        int pid = waiter.orTimeout(5, TimeUnit.SECONDS).join();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            if (Boolean.TRUE.equals(inspector.queryForObject("""
                    SELECT EXISTS (SELECT 1 FROM pg_stat_activity
                        WHERE pid = ? AND wait_event_type = 'Lock' AND wait_event = ?)
                    """, Boolean.class, pid, event))) {
                return;
            }
            Thread.yield();
        }
        fail("Expected PostgreSQL waiter " + event);
    }

    private static long posAuditCount(UUID terminal) {
        return inspector.queryForObject("SELECT count(*) FROM commerce.pos_audit_event WHERE terminal_id = ?",
                Long.class, terminal);
    }

    private static ObjectNode posIssue(String purpose) {
        return JSON.createObjectNode().put("purpose", purpose).put("nonce", posBytes(32));
    }

    private static JsonNode posIssueEnrollment(PosScope scope, UUID installation, String key) {
        return pos(scope, "ISSUE", posIssue("ENROLL").put("installationId", installation.toString())
                .put("name", "Terminal de prueba").put("publicKey", key));
    }

    private static ObjectNode posProof(String action, JsonNode issued) {
        JsonNode context = issued.get("context");
        ObjectNode proof = JSON.createObjectNode().put("action", action)
                .put("challengeId", context.get("challengeId").asText());
        for (String id : List.of("intentId", "terminalId")) {
            if (!context.get(id).isNull()) {
                proof.put(id, context.get(id).asText());
            }
        }
        return proof;
    }

    private static String posFixtureKey() {
        // SQL tests exercise the trusted Java boundary using a syntactically valid point representation.
        byte[] bytes = new byte[65];
        RANDOM.nextBytes(bytes);
        bytes[0] = 4;
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static String posBytes(int length) {
        byte[] bytes = new byte[length];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static PosScope posScope() {
        UUID actor = user();
        UUID tenant = tenant(actor);
        UUID store = operationalStore(tenant, actor);
        String session = UUID.randomUUID().toString();
        long now = System.currentTimeMillis();
        inspector.update("""
                INSERT INTO commerce.spring_session(primary_id, session_id, creation_time, last_access_time,
                    max_inactive_interval, expiry_time, principal_name)
                VALUES (?, ?, ?, ?, 1800, ?, ?)
                """, UUID.randomUUID().toString(), session, now, now, now + 1_800_000, actor.toString());
        return new PosScope(actor, tenant, store, session, now + 1_800_000);
    }

    private static JsonNode pos(PosScope scope, String operation, ObjectNode input) {
        return transaction.execute(status -> invokePos(runtime, scope, operation, input));
    }

    private static JsonNode invokePos(JdbcTemplate jdbc, PosScope scope, String operation, ObjectNode input) {
        String response = jdbc.queryForObject(
                "SELECT commerce.pos_command(?, ?, ?, ?, ?, ?, ?, ?::jsonb)::text", String.class,
                scope.actor(), scope.tenant(), scope.store(), scope.sessionId(), scope.deadline(),
                "test:" + scope.sessionId(), operation, input.toString());
        try {
            return JSON.readTree(response);
        } catch (java.io.IOException failure) {
            throw new IllegalStateException("Invalid POS database response", failure);
        }
    }

    private record PosScope(UUID actor, UUID tenant, UUID store, String sessionId, long deadline) { }

    private static void applyCashRegisterAccessTransition(JdbcTemplate jdbc, UUID tenant, UUID admin,
                                                          UUID actor, String transition) {
        if (transition.equals("SUSPENSION")) {
            assertTrue(jdbc.queryForObject("SELECT commerce.suspend_global_user(?)", Boolean.class, actor));
            return;
        }
        context(jdbc, admin, tenant);
        if (transition.equals("DEMOTION")) {
            jdbc.queryForList("SELECT commerce.assign_membership(?, ?, 'MEMBER')", tenant, actor);
        } else {
            jdbc.queryForList("SELECT commerce.revoke_membership(?, ?)", tenant, actor);
        }
    }

    private static void invokeCashRegisterChange(JdbcTemplate jdbc, UUID tenant, UUID store, UUID register,
                                                 String action, String value, String etag) {
        jdbc.queryForList("SELECT commerce.change_cash_register(?, ?, ?, ?, ?, ?, NULL)",
                tenant, store, register, action, value, etag);
    }

    private static List<String> cashAudit(UUID tenant, UUID store, UUID actor) {
        return transaction.execute(status -> {
            operationalContext(tenant, store, actor);
            return runtime.queryForList("SELECT body FROM commerce.list_cash_register_audit(?, ?, NULL, NULL, 10)",
                    String.class, tenant, store);
        });
    }

    private static Map<String, Object> createRegister(UUID tenant, UUID store, UUID actor, String code, String name) {
        return transaction.execute(status -> {
            operationalContext(tenant, store, actor);
            return runtime.queryForMap("SELECT * FROM commerce.create_cash_register(?, ?, ?, ?, NULL)",
                    tenant, store, code, name);
        });
    }

    private static String registerTag(UUID tenant, UUID store, UUID actor, UUID register) {
        return transaction.execute(status -> {
            operationalContext(tenant, store, actor);
            return runtime.queryForObject("SELECT etag FROM commerce.get_cash_register(?, ?, ?)",
                    String.class, tenant, store, register);
        });
    }

    private static void changeRegister(UUID tenant, UUID store, UUID actor, UUID register,
                                       String action, String value, String etag) {
        transaction.executeWithoutResult(status -> {
            operationalContext(tenant, store, actor);
            invokeCashRegisterChange(runtime, tenant, store, register, action, value, etag);
        });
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
