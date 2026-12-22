package com.commercesaas.pos;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import com.commercesaas.identity.api.BrowserSession;
import com.commercesaas.testing.DatabaseRoles;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.github.dockerjava.api.model.ExposedPort;
import com.github.dockerjava.api.model.PortBinding;
import com.github.dockerjava.api.model.Ports;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;
import org.springframework.session.SessionRepository;
import org.springframework.session.jdbc.JdbcIndexedSessionRepository;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

@Testcontainers
class PosProtocolIT {
    @Container
    static final PostgreSQLContainer<?> POSTGRES = DatabaseRoles.configure(new PostgreSQLContainer<>(
            DockerImageName.parse(System.getProperty("postgres.test.image", "postgres@sha256:e7642ac3e515e24afb33f63eb6a21f3326e4c0ae6110129f5ef206ee48502c93"))
                    .asCompatibleSubstituteFor("postgres"))
            .withCreateContainerCmdModifier(command -> command.getHostConfig().withPortBindings(
                    new PortBinding(Ports.Binding.bindIpAndPort("127.0.0.1", 0), ExposedPort.tcp(5432)))));
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Base64.Encoder BASE64 = Base64.getUrlEncoder().withoutPadding();
    private static JdbcTemplate inspector;
    private static TransactionTemplate inspectorTx;
    private static JdbcTemplate runtime;
    private static TransactionTemplate runtimeTx;
    private static JdbcIndexedSessionRepository sessions;
    private static MockMvc mvc;

    record Scope(UUID actor, UUID tenant, UUID store, UUID register, MockHttpSession session) {
        String base() {
            return "/api/tenants/" + tenant + "/stores/" + store;
        }
        String terminal(String id) {
            return base() + "/pos-terminals/" + id;
        }
    }

    @BeforeAll
    static void setup() throws Exception {
        var admin = DatabaseRoles.datasource(POSTGRES, POSTGRES.getUsername(), POSTGRES.getPassword());
        DatabaseRoles.provision(POSTGRES);
        var migrator = DatabaseRoles.datasource(POSTGRES, DatabaseRoles.MIGRATOR, DatabaseRoles.MIGRATOR_PASSWORD);
        Flyway.configure().dataSource(migrator).load().migrate();
        inspector = new JdbcTemplate(admin);
        inspectorTx = new TransactionTemplate(new DataSourceTransactionManager(admin));
        var app = DatabaseRoles.datasource(POSTGRES, DatabaseRoles.RUNTIME, DatabaseRoles.RUNTIME_PASSWORD);
        runtime = new JdbcTemplate(app);
        var manager = new DataSourceTransactionManager(app);
        runtimeTx = new TransactionTemplate(manager);
        sessions = new JdbcIndexedSessionRepository(runtime, runtimeTx);
        sessions.setTableName("commerce.spring_session");

        var interceptor = new TransactionInterceptor();
        interceptor.setTransactionManager(manager);
        interceptor.setTransactionAttributeSource(new AnnotationTransactionAttributeSource());
        interceptor.afterPropertiesSet();
        var proxy = new ProxyFactory(new PosService(runtime, JSON, BASE64.encodeToString(new byte[32])));
        proxy.setProxyTargetClass(true);
        proxy.addAdvice(interceptor);
        mvc = MockMvcBuilders.standaloneSetup(new PosController((PosService) proxy.getProxy()))
                .setControllerAdvice(new PosErrors()).build();
    }

    @Test
    void verifiesPurposeScopeSignatureExpiryAndReplay() throws Exception {
        Scope scope = scope();
        Scope other = scope();
        KeyPair keys = keys();
        String terminal = enroll(scope, keys);
        JsonNode authorize = authorizeChallenge(scope, terminal);
        expect(scope, post(scope.terminal(terminal) + "/eligibility").contentType("application/json")
                .content(proof(authorize, keys).toString()), 404, "NOT_FOUND");
        authorize(scope, terminal, authorize, keys);
        JsonNode wrongPurpose = authorizeChallenge(scope, terminal);
        check(scope, terminal, wrongPurpose, keys, 404);
        authorize(scope, terminal, wrongPurpose, keys);
        JsonNode check = issue(scope, command("CHECK").put("terminalId", terminal), null);
        Scope otherSession = new Scope(scope.actor(), scope.tenant(), scope.store(), scope.register(), session(scope.actor()));
        check(otherSession, terminal, check, keys, 404);
        var modified = proof(check, keys).put("signature", signAlteredBytes(check, keys));
        expect(scope, post(scope.terminal(terminal) + "/eligibility").contentType("application/json")
                .content(modified.toString()), 404, "NOT_FOUND");
        expect(other, post(other.terminal(terminal) + "/eligibility").contentType("application/json")
                .content(proof(check, keys).toString()), 404, "NOT_FOUND");
        check(scope, terminal, check, keys(), 404);
        check(scope, terminal, check, keys, 204);
        check(scope, terminal, check, keys, 404);

        JsonNode expired = issue(scope, command("CHECK").put("terminalId", terminal), null);
        inspector.update("""
                UPDATE commerce.pos_challenge SET issued_at = clock_timestamp() - INTERVAL '2 minutes',
                    expires_at = clock_timestamp() - INTERVAL '1 minute' WHERE id = ?::uuid
                """, expired.required("challengeId").asText());
        check(scope, terminal, expired, keys, 404);
    }

    @Test
    void conditionalDetailAndProofInvalidateAfterAuthorityRecovery() throws Exception {
        Scope scope = scope();
        KeyPair keys = keys();
        String terminal = enroll(scope, keys);
        String etag = tag(scope, terminal);
        assertEquals(etag, request(scope, get(scope.terminal(terminal)).header("If-Match", etag), 200)
                .getResponse().getHeader("ETag"));
        var notModified = request(scope, get(scope.terminal(terminal)).header("If-None-Match", "W/" + etag), 304)
                .getResponse();
        assertEquals("", notModified.getContentAsString());
        assertEquals(etag, notModified.getHeader("ETag"));
        assertEquals("no-store", notModified.getHeader("Cache-Control"));
        expect(scope, get(scope.terminal(terminal)).header("If-Match", "W/" + etag)
                .header("If-None-Match", etag), 412, "PRECONDITION_FAILED");
        JsonNode stale = authorizeChallenge(scope, terminal);
        inspector.update("UPDATE commerce.global_user SET status = 'SUSPENDED' WHERE id = ?", scope.actor());
        expect(scope, get(scope.terminal(terminal)).header("If-None-Match", etag), 401, "SESSION_REQUIRED");
        inspector.update("UPDATE commerce.global_user SET status = 'ACTIVE' WHERE id = ?", scope.actor());
        expect(scope, get(scope.terminal(terminal)).header("If-Match", etag), 412, "PRECONDITION_FAILED");
        expect(scope, patch(scope.terminal(terminal)).header("If-Match", tag(scope, terminal))
                .contentType("application/json").content(authorizeBody(scope, stale, keys).toString()),
                409, "POS_PROOF_INVALID");
        String recoveredTag = tag(scope, terminal);
        JsonNode membershipProof = authorizeChallenge(scope, terminal);
        inspector.update("""
                UPDATE commerce.tenant_membership SET status = 'REVOKED' WHERE tenant_id = ? AND user_id = ?
                """, scope.tenant(), scope.actor());
        expect(scope, get(scope.terminal(terminal)).header("If-None-Match", recoveredTag), 404, "NOT_FOUND");
        inspector.update("""
                UPDATE commerce.tenant_membership SET status = 'ACTIVE' WHERE tenant_id = ? AND user_id = ?
                """, scope.tenant(), scope.actor());
        expect(scope, get(scope.terminal(terminal)).header("If-Match", recoveredTag),
                412, "PRECONDITION_FAILED");
        expect(scope, patch(scope.terminal(terminal)).header("If-Match", tag(scope, terminal))
                .contentType("application/json").content(authorizeBody(scope, membershipProof, keys).toString()),
                409, "POS_PROOF_INVALID");
        authorize(scope, terminal, authorizeChallenge(scope, terminal), keys);
    }

    @Test
    void removesOldRotationKeyForFreshChallengeAndRollsBackAuditFailure() throws Exception {
        Scope scope = scope();
        KeyPair old = keys();
        String terminal = enroll(scope, old);
        JsonNode authorize = authorizeChallenge(scope, terminal);
        String tag = tag(scope, terminal);
        inspector.execute("""
                CREATE FUNCTION commerce.pos_protocol_test_audit_failure() RETURNS trigger
                LANGUAGE plpgsql AS $body$
                BEGIN
                    IF NEW.action = 'AUTHORIZED' THEN
                        RAISE EXCEPTION 'synthetic audit failure' USING ERRCODE = 'P9000';
                    END IF;
                    RETURN NEW;
                END
                $body$
                """);
        inspector.execute("""
                CREATE TRIGGER pos_protocol_test_fail_audit BEFORE INSERT ON commerce.pos_audit_event
                FOR EACH ROW EXECUTE FUNCTION commerce.pos_protocol_test_audit_failure()
                """);
        try {
            expect(scope, patch(scope.terminal(terminal)).header("If-Match", tag)
                    .contentType("application/json").content(authorizeBody(scope, authorize, old).toString()),
                    503, "SERVICE_UNAVAILABLE");
            assertEquals("PENDING", detail(scope, terminal).path("state").asText());
            assertNull(inspector.queryForObject("SELECT consumed_at FROM commerce.pos_challenge WHERE id = ?::uuid",
                    java.sql.Timestamp.class, authorize.required("challengeId").asText()));
        } finally {
            inspector.execute("DROP TRIGGER pos_protocol_test_fail_audit ON commerce.pos_audit_event");
            inspector.execute("DROP FUNCTION commerce.pos_protocol_test_audit_failure()");
        }
        authorize(scope, terminal, authorize, old);
        KeyPair replacement = keys();
        String currentTag = tag(scope, terminal);
        JsonNode rotation = issue(scope, command("ROTATE").put("terminalId", terminal)
                .put("candidatePublicKey", publicKey(replacement)), currentTag);
        ObjectNode body = object().put("action", "ROTATE").put("candidateSignature", signature(rotation, replacement));
        body.set("proof", proof(rotation, old));
        request(scope, patch(scope.terminal(terminal)).header("If-Match", currentTag)
                .contentType("application/json").content(body.toString()), 204);
        JsonNode fresh = issue(scope, command("CHECK").put("terminalId", terminal), null);
        check(scope, terminal, fresh, old, 404);
        check(scope, terminal, fresh, replacement, 204);
        assertEquals("2", detail(scope, terminal).path("credentialGeneration").asText());
        assertEquals(3, inspector.queryForObject("""
                SELECT count(*) FROM commerce.pos_audit_event WHERE terminal_id = ?::uuid
                """, Integer.class, terminal));
    }

    @Test
    void logoutWaitsForHoldingMutationAndStaleJdbcSaveCannotRestoreSession() throws Exception {
        Scope scope = scope();
        KeyPair key = keys();
        String terminal = enroll(scope, key);
        JsonNode challenge = authorizeChallenge(scope, terminal);
        String tag = tag(scope, terminal);
        var staleSave = staleSave(sessions, scope.session().getId());
        CountDownLatch mutated = new CountDownLatch(1);
        CountDownLatch commit = new CountDownLatch(1);
        CompletableFuture<Integer> holderPid = new CompletableFuture<>();
        CompletableFuture<Integer> logoutPid = new CompletableFuture<>();
        CompletableFuture<Void> write = CompletableFuture.runAsync(() -> runtimeTx.executeWithoutResult(status -> {
            holderPid.complete(runtime.queryForObject("SELECT pg_backend_pid()", Integer.class));
            try {
                request(scope, patch(scope.terminal(terminal)).header("If-Match", tag)
                        .contentType("application/json").content(authorizeBody(scope, challenge, key).toString()), 204);
            } catch (Exception failure) {
                throw new IllegalStateException(failure);
            }
            mutated.countDown();
            await(commit);
        }));
        try {
            await(mutated);
            CompletableFuture<Void> logout = CompletableFuture.runAsync(() -> inspectorTx.executeWithoutResult(status -> {
                logoutPid.complete(inspector.queryForObject("SELECT pg_backend_pid()", Integer.class));
                inspector.update("DELETE FROM commerce.spring_session WHERE session_id = ?", scope.session().getId());
            }));
            int holder = holderPid.get(8, TimeUnit.SECONDS);
            int waiter = logoutPid.get(8, TimeUnit.SECONDS);
            waitForBlock(waiter, holder);
            commit.countDown();
            write.get(8, TimeUnit.SECONDS);
            logout.get(8, TimeUnit.SECONDS);
        } finally {
            commit.countDown();
        }
        Scope replacement = new Scope(scope.actor(), scope.tenant(), scope.store(), scope.register(), session(scope.actor()));
        String staleId = staleSave.get();
        assertNull(findSession(sessions, scope.session().getId()));
        assertNull(findSession(sessions, staleId));
        assertNotNull(findSession(sessions, replacement.session().getId()));
        expect(scope, get(scope.terminal(terminal)), 401, "SESSION_REQUIRED");
        assertEquals("AUTHORIZED", detail(replacement, terminal).path("state").asText());
        expect(replacement, patch(replacement.terminal(terminal)).header("If-Match", tag(replacement, terminal))
                .contentType("application/json").content(authorizeBody(replacement, challenge, key).toString()),
                409, "POS_PROOF_INVALID");
        logoutWins(replacement, terminal);
    }

    private static void logoutWins(Scope scope, String terminal) throws Exception {
        String etag = tag(scope, terminal);
        CountDownLatch deleted = new CountDownLatch(1);
        CountDownLatch commit = new CountDownLatch(1);
        CompletableFuture<Integer> logoutPid = new CompletableFuture<>();
        CompletableFuture<Integer> mutationPid = new CompletableFuture<>();
        var logout = CompletableFuture.runAsync(() -> inspectorTx.executeWithoutResult(status -> {
            logoutPid.complete(inspector.queryForObject("SELECT pg_backend_pid()", Integer.class));
            inspector.update("DELETE FROM commerce.spring_session WHERE session_id = ?", scope.session().getId());
            deleted.countDown();
            await(commit);
        }));
        try {
            await(deleted);
            var mutation = CompletableFuture.runAsync(() -> runtimeTx.executeWithoutResult(status -> {
                mutationPid.complete(runtime.queryForObject("SELECT pg_backend_pid()", Integer.class));
                try {
                    expect(scope, patch(scope.terminal(terminal)).header("If-Match", etag)
                            .contentType("application/json")
                            .content(object().put("action", "REVOKE").put("reason", "LOST").toString()),
                            401, "SESSION_REQUIRED");
                } catch (Exception failure) {
                    throw new IllegalStateException(failure);
                }
            }));
            waitForBlock(mutationPid.get(8, TimeUnit.SECONDS), logoutPid.get(8, TimeUnit.SECONDS));
            commit.countDown();
            logout.get(8, TimeUnit.SECONDS);
            mutation.get(8, TimeUnit.SECONDS);
        } finally {
            commit.countDown();
        }
        assertEquals("AUTHORIZED", inspector.queryForObject(
                "SELECT state FROM commerce.pos_terminal WHERE id = ?::uuid", String.class, terminal));
    }

    @Test
    void expiryAfterLockWaitAndPersistedPrincipalAreRevalidated() throws Exception {
        Scope scope = scope();
        String terminal = enroll(scope, keys());
        CountDownLatch locked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CompletableFuture<Integer> holderPid = new CompletableFuture<>();
        var blocker = CompletableFuture.runAsync(() -> inspectorTx.executeWithoutResult(status -> {
            holderPid.complete(inspector.queryForObject("SELECT pg_backend_pid()", Integer.class));
            inspector.queryForList("SELECT pg_advisory_xact_lock(hashtextextended(?::text, 485631))",
                    scope.tenant().toString());
            locked.countDown();
            await(release);
        }));
        try {
            await(locked);
            CompletableFuture<Integer> waitingPid = new CompletableFuture<>();
            var request = CompletableFuture.runAsync(() -> runtimeTx.executeWithoutResult(status -> {
                waitingPid.complete(runtime.queryForObject("SELECT pg_backend_pid()", Integer.class));
                try {
                    expect(scope, get(scope.terminal(terminal)), 401, "SESSION_REQUIRED");
                } catch (Exception failure) {
                    throw new IllegalStateException(failure);
                }
            }));
            waitForBlock(waitingPid.get(8, TimeUnit.SECONDS), holderPid.get(8, TimeUnit.SECONDS));
            inspector.update("""
                    UPDATE commerce.spring_session
                    SET expiry_time = floor(extract(epoch FROM clock_timestamp()) * 1000)::bigint - 1
                    WHERE session_id = ?
                    """, scope.session().getId());
            release.countDown();
            request.get(8, TimeUnit.SECONDS);
            blocker.get(8, TimeUnit.SECONDS);
        } finally {
            release.countDown();
        }
        Scope replacement = new Scope(scope.actor(), scope.tenant(), scope.store(), scope.register(), session(scope.actor()));
        inspector.update("UPDATE commerce.spring_session SET principal_name = ? WHERE session_id = ?",
                UUID.randomUUID().toString(), replacement.session().getId());
        expect(replacement, get(replacement.terminal(terminal)), 401, "SESSION_REQUIRED");
    }

    private static void waitForBlock(int waiter, int holder) throws InterruptedException {
        for (int attempt = 0; attempt < 200; attempt++) {
            if (Boolean.TRUE.equals(inspector.queryForObject(
                    "SELECT ? = ANY(pg_blocking_pids(?))", Boolean.class, holder, waiter))) {
                return;
            }
            Thread.sleep(20);
        }
        fail("No observable blocking relationship for the two PostgreSQL connections");
    }

    private static void await(CountDownLatch latch) {
        try {
            assertTrue(latch.await(8, TimeUnit.SECONDS), "Timed out waiting for transaction barrier");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            fail(interrupted);
        }
    }

    @Test
    void preservesHistoricalEtagAfterRotationInDestination() throws Exception {
        Scope origin = scope();
        Scope destination = scope();

        KeyPair originalKey = keys();
        KeyPair replacementKey = keys();

        String installationId = UUID.randomUUID().toString();
        String installationName = "Historical ETag test";

        JsonNode initialChallenge = issue(origin, command("ENROLL")
                .put("installationId", installationId)
                .put("name", installationName)
                .put("publicKey", publicKey(originalKey)), null);

        ObjectNode initialBody = object()
                .put("intentId", initialChallenge.required("intentId").asText());

        initialBody.set("proof", proof(initialChallenge, originalKey));

        String originTerminal = parse(request(origin,
                post(origin.base() + "/pos-terminals")
                        .contentType("application/json")
                        .content(initialBody.toString()), 201)
                .getResponse().getContentAsString(StandardCharsets.UTF_8))
                .required("id").asText();

        authorize(origin, originTerminal,
                authorizeChallenge(origin, originTerminal), originalKey);

        request(origin, patch(origin.terminal(originTerminal))
                .header("If-Match", tag(origin, originTerminal))
                .contentType("application/json")
                .content(object().put("action", "REVOKE")
                        .put("reason", "TRANSFER").toString()), 204);

        var historical = request(origin,
                get(origin.terminal(originTerminal)), 200).getResponse();

        String historicalTag = historical.getHeader("ETag");
        byte[] historicalBody = historical.getContentAsByteArray();

        assertNotNull(historicalTag);
        assertTrue(historicalTag.startsWith("\"pos1."));
        assertEquals("REVOKED",
                parse(historical.getContentAsString(StandardCharsets.UTF_8))
                        .required("state").asText());

        JsonNode transferChallenge = issue(destination, command("ENROLL")
                .put("installationId", installationId)
                .put("name", installationName)
                .put("publicKey", publicKey(originalKey)), null);

        ObjectNode transferBody = object()
                .put("intentId", transferChallenge.required("intentId").asText());

        transferBody.set("proof", proof(transferChallenge, originalKey));

        String destinationTerminal = parse(request(destination,
                post(destination.base() + "/pos-terminals")
                        .contentType("application/json")
                        .content(transferBody.toString()), 201)
                .getResponse().getContentAsString(StandardCharsets.UTF_8))
                .required("id").asText();

        assertNotEquals(originTerminal, destinationTerminal);

        authorize(destination, destinationTerminal,
                authorizeChallenge(destination, destinationTerminal), originalKey);

        var afterTransfer = request(origin,
                get(origin.terminal(originTerminal)), 200).getResponse();

        assertEquals(historicalTag, afterTransfer.getHeader("ETag"));
        assertArrayEquals(historicalBody, afterTransfer.getContentAsByteArray());

        String destinationTag = tag(destination, destinationTerminal);

        JsonNode beforeRotation = detail(destination, destinationTerminal);

        long previousGeneration = Long.parseLong(
                beforeRotation.required("credentialGeneration").asText());

        JsonNode rotation = issue(destination, command("ROTATE")
                .put("terminalId", destinationTerminal)
                .put("candidatePublicKey", publicKey(replacementKey)),
                destinationTag);

        ObjectNode rotationBody = object().put("action", "ROTATE")
                .put("candidateSignature", signature(rotation, replacementKey));

        rotationBody.set("proof", proof(rotation, originalKey));

        request(destination, patch(destination.terminal(destinationTerminal))
                .header("If-Match", destinationTag)
                .contentType("application/json")
                .content(rotationBody.toString()), 204);

        JsonNode afterRotation = detail(destination, destinationTerminal);

        assertEquals(previousGeneration + 1, Long.parseLong(
                afterRotation.required("credentialGeneration").asText()));

        assertNotEquals(destinationTag, tag(destination, destinationTerminal));

        assertEquals("AUTHORIZED", afterRotation.required("state").asText());

        JsonNode freshCheck = issue(destination,
                command("CHECK").put("terminalId", destinationTerminal), null);

        check(destination, destinationTerminal, freshCheck, originalKey, 404);
        check(destination, destinationTerminal, freshCheck, replacementKey, 204);

        var historicalAfterRotation = request(origin,
                get(origin.terminal(originTerminal)), 200).getResponse();

        assertEquals(historicalTag, historicalAfterRotation.getHeader("ETag"));
        assertArrayEquals(historicalBody,
                historicalAfterRotation.getContentAsByteArray());

        var conditional = request(origin, get(origin.terminal(originTerminal))
                .header("If-None-Match", historicalTag), 304).getResponse();

        assertEquals(historicalTag, conditional.getHeader("ETag"));
        assertEquals(0, conditional.getContentAsByteArray().length);
        assertEquals("no-store", conditional.getHeader("Cache-Control"));
    }


    @Test
    void enforcesPosRoleMatrixAndOperatorProjection() throws Exception {
        Scope admin = scope();
        Scope manager = asMember(admin, "RESPONSABLE_SUCURSAL");
        Scope operator = asMember(admin, "OPERADOR_CAJA");
        Scope member = asMember(admin, null);

        KeyPair key = keys();
        String authorized = enroll(manager, key);
        authorize(manager, authorized,
                authorizeChallenge(manager, authorized), key);

        String pending = enroll(admin, keys());
        String revoked = enroll(admin, keys());

        request(admin, patch(admin.terminal(revoked))
                .header("If-Match", tag(admin, revoked))
                .contentType("application/json")
                .content(object().put("action", "REVOKE")
                        .put("reason", "OTHER").toString()), 204);

        String listing = admin.base() + "/pos-terminals";
        String audit = admin.base() + "/pos-terminal-audit";
        String history = admin.terminal(authorized) + "/history";

        assertEquals(3, parse(request(admin, get(listing), 200)
                .getResponse().getContentAsString())
                .required("items").size());

        request(admin, get(audit), 200);
        request(manager, get(history), 200);
        expect(manager, get(audit), 403, "FORBIDDEN");

        JsonNode items = parse(request(operator, get(listing), 200)
                .getResponse().getContentAsString())
                .required("items");

        assertEquals(1, items.size());

        JsonNode item = items.get(0);

        assertEquals(3, item.size());
        assertEquals(authorized, item.required("id").asText());
        assertEquals(admin.register().toString(),
                item.required("cashRegisterId").asText());
        assertTrue(item.has("name"));

        expect(operator, get(operator.terminal(authorized)),
                403, "FORBIDDEN");
        expect(operator, get(history), 403, "FORBIDDEN");
        expect(operator, get(audit), 403, "FORBIDDEN");

        expect(operator, post(listing)
                .contentType("application/json")
                .content("{}"), 403, "FORBIDDEN");

        expect(member, get(listing), 404, "NOT_FOUND");

        for (String id : new String[]{pending, revoked}) {
            expect(operator,
                    post(operator.base() + "/pos-terminal-challenges")
                    .contentType("application/json")
                    .content(command("CHECK")
                            .put("terminalId", id).toString()),
                    404, "NOT_FOUND");
        }

        check(operator, authorized,
                issue(operator, command("CHECK")
                        .put("terminalId", authorized), null),
                key, 204);

        JsonNode stale = issue(operator, command("CHECK")
                .put("terminalId", authorized), null);

        inspector.update("""
                UPDATE commerce.store_operational_assignment
                SET status = 'REVOKED', revision = revision + 1
                WHERE tenant_id = ? AND store_id = ? AND user_id = ?
                """, operator.tenant(), operator.store(), operator.actor());

        expect(operator, get(listing), 404, "NOT_FOUND");

        inspector.update("""
                UPDATE commerce.store_operational_assignment
                SET status = 'ACTIVE', revision = revision + 1
                WHERE tenant_id = ? AND store_id = ? AND user_id = ?
                """, operator.tenant(), operator.store(), operator.actor());

        check(operator, authorized, stale, key, 404);

        check(operator, authorized,
                issue(operator, command("CHECK")
                        .put("terminalId", authorized), null),
                key, 204);

        UUID otherStore = UUID.randomUUID();

        runtimeTx.executeWithoutResult(status -> {
            runtime.queryForList(
                    "SELECT set_config('commerce.actor_id', ?, true)",
                    admin.actor().toString());

            runtime.queryForList(
                    "SELECT set_config('commerce.tenant_id', ?, true)",
                    admin.tenant().toString());

            runtime.queryForList(
                    "SELECT set_config('commerce.store_id', ?, true)",
                    otherStore.toString());

            runtime.update("""
                    INSERT INTO commerce.store(tenant_id,id,code,name)
                    VALUES (?,?,'POS-OTHER','Other POS')
                    """, admin.tenant(), otherStore);
        });

        Scope elsewhere = new Scope(
                manager.actor(), admin.tenant(), otherStore,
                admin.register(), manager.session());

        expect(elsewhere, get(elsewhere.base() + "/pos-terminals"),
                404, "NOT_FOUND");
    }


    @Test
    void offlineDesignationRequiresAdminAndStrongTagAndAuditsOnlyEffectiveChanges() throws Exception {
        Scope admin = scope();
        Scope manager = asMember(admin, "RESPONSABLE_SUCURSAL");
        Scope operator = asMember(admin, "OPERADOR_CAJA");
        Scope foreign = scope();
        KeyPair firstKey = keys();
        KeyPair secondKey = keys();
        String first = enroll(admin, firstKey);
        String second = enroll(admin, secondKey);
        String pending = enroll(admin, keys());
        assertFalse(detail(admin, first).required("offlineDesignated").asBoolean());
        offline(admin, pending, "OFFLINE_WITHDRAW", tag(admin, pending), 204);
        offline(admin, pending, "OFFLINE_GRANT", tag(admin, pending), 409);
        authorize(admin, first, authorizeChallenge(admin, first), firstKey);
        authorize(admin, second, authorizeChallenge(admin, second), secondKey);
        String before = tag(admin, first);
        offline(manager, first, "OFFLINE_GRANT", tag(manager, first), 403);
        offline(operator, first, "OFFLINE_GRANT", before, 403);
        offline(foreign, first, "OFFLINE_GRANT", before, 404);
        offline(admin, first, "OFFLINE_GRANT", null, 428);
        offline(admin, first, "OFFLINE_GRANT", "invalid", 400);
        expect(admin, patch(admin.terminal(first)).header("If-Match", before)
                .contentType("application/json").content("{\"action\":\"OFFLINE_GRANT\",\"proof\":null}"),
                400, "BAD_REQUEST");
        JsonNode oldCheck = issue(admin, command("CHECK").put("terminalId", first), null);
        offline(admin, first, "OFFLINE_GRANT", before, 204);
        assertTrue(detail(manager, first).required("offlineDesignated").asBoolean());
        String current = tag(admin, first);
        assertNotEquals(before, current);
        offline(admin, first, "OFFLINE_GRANT", before, 412);
        offline(admin, first, "OFFLINE_GRANT", current, 204);
        assertEquals(current, tag(admin, first));
        offline(admin, second, "OFFLINE_GRANT", tag(admin, second), 409);
        offline(admin, pending, "OFFLINE_WITHDRAW", tag(admin, pending), 409);
        check(admin, first, oldCheck, firstKey, 404);
        check(admin, first, issue(admin, command("CHECK").put("terminalId", first), null), firstKey, 204);
        JsonNode operatorItems = parse(request(operator, get(admin.base() + "/pos-terminals"), 200)
                .getResponse().getContentAsString()).required("items");
        for (JsonNode item : operatorItems) {
            assertEquals(3, item.size());
            assertFalse(item.has("offlineDesignated"));
        }
        offline(admin, first, "OFFLINE_WITHDRAW", current, 204);
        String withdrawn = tag(admin, first);
        assertFalse(detail(admin, first).required("offlineDesignated").asBoolean());
        offline(admin, first, "OFFLINE_WITHDRAW", withdrawn, 204);
        assertEquals(withdrawn, tag(admin, first));
        assertEquals(4, inspector.queryForObject(
                "SELECT count(*) FROM commerce.pos_audit_event WHERE terminal_id = ?::uuid", Integer.class, first));
        JsonNode events = parse(request(admin, get(admin.base() + "/pos-terminal-audit"), 200)
                .getResponse().getContentAsString()).required("items");
        int matching = 0;
        for (JsonNode event : events) {
            if (!first.equals(event.required("terminalId").asText())) continue;
            switch (event.required("action").asText()) {
                case "ENROLLED" -> {
                    assertTrue(event.required("previousOfflineDesignated").isNull());
                    assertFalse(event.required("newOfflineDesignated").asBoolean());
                }
                case "OFFLINE_GRANTED" -> {
                    assertFalse(event.required("previousOfflineDesignated").asBoolean());
                    assertTrue(event.required("newOfflineDesignated").asBoolean());
                    matching++;
                }
                case "OFFLINE_WITHDRAWN" -> {
                    assertTrue(event.required("previousOfflineDesignated").asBoolean());
                    assertFalse(event.required("newOfflineDesignated").asBoolean());
                    matching++;
                }
            }
        }
        assertEquals(2, matching);
        offline(admin, second, "OFFLINE_GRANT", tag(admin, second), 204);
        request(admin, patch(admin.terminal(second)).header("If-Match", tag(admin, second))
                .contentType("application/json").content(object().put("action", "REVOKE").put("reason", "OTHER").toString()), 204);
        String revoked = tag(admin, second);
        offline(admin, second, "OFFLINE_WITHDRAW", revoked, 204);
        assertEquals(revoked, tag(admin, second));
        assertFalse(detail(admin, second).required("offlineDesignated").asBoolean());
        assertTrue(inspector.queryForObject("""
                SELECT previous_offline_designated AND NOT new_offline_designated
                FROM commerce.pos_audit_event WHERE terminal_id = ?::uuid AND action = 'REVOKED'
                """, Boolean.class, second));
    }

    @Test
    void offlineRotationAndAuditRollbackKeepRevisionAndOnlineGuard() throws Exception {
        Scope admin = scope();
        Scope manager = asMember(admin, "RESPONSABLE_SUCURSAL");
        KeyPair old = keys();
        String terminal = enroll(admin, old);
        authorize(admin, terminal, authorizeChallenge(admin, terminal), old);
        String initial = tag(admin, terminal);
        UUID secondRegister = runtimeTx.execute(status -> {
            runtime.queryForList("SELECT set_config('commerce.actor_id', ?, true)", admin.actor().toString());
            runtime.queryForList("SELECT set_config('commerce.tenant_id', ?, true)", admin.tenant().toString());
            runtime.queryForList("SELECT set_config('commerce.store_id', ?, true)", admin.store().toString());
            return UUID.fromString(parse(runtime.queryForObject("""
                    SELECT body FROM commerce.create_cash_register(?, ?, 'POS2', 'Caja 2', NULL)
                    """, String.class, admin.tenant(), admin.store())).required("id").asText());
        });
        inspector.execute("""
                CREATE FUNCTION commerce.pos_offline_test_audit_failure() RETURNS trigger
                LANGUAGE plpgsql AS $body$
                BEGIN
                    IF NEW.action = 'OFFLINE_GRANTED' THEN
                        RAISE EXCEPTION 'synthetic audit failure' USING ERRCODE = 'P9000';
                    END IF;
                    RETURN NEW;
                END
                $body$
                """);
        inspector.execute("""
                CREATE TRIGGER pos_offline_test_fail_audit BEFORE INSERT ON commerce.pos_audit_event
                FOR EACH ROW EXECUTE FUNCTION commerce.pos_offline_test_audit_failure()
                """);
        try {
            offline(admin, terminal, "OFFLINE_GRANT", initial, 503);
            assertEquals(initial, tag(admin, terminal));
            assertFalse(detail(admin, terminal).required("offlineDesignated").asBoolean());
        } finally {
            inspector.execute("DROP TRIGGER pos_offline_test_fail_audit ON commerce.pos_audit_event");
            inspector.execute("DROP FUNCTION commerce.pos_offline_test_audit_failure()");
        }
        offline(admin, terminal, "OFFLINE_GRANT", initial, 204);
        String granted = tag(admin, terminal);
        ObjectNode relink = command("AUTHORIZE").put("terminalId", terminal).put("cashRegisterId", secondRegister.toString());
        String challengePath = admin.base() + "/pos-terminal-challenges";
        expect(admin, post(challengePath).contentType("application/json").content(relink.toString())
                .header("If-Match", initial), 412, "PRECONDITION_FAILED");
        expect(admin, post(challengePath).contentType("application/json").content(relink.toString())
                .header("If-Match", granted), 409, "POS_CONFLICT");
        authorize(admin, terminal, authorizeChallenge(admin, terminal), old);
        assertEquals(granted, tag(admin, terminal));
        KeyPair replacement = keys();
        JsonNode rotation = issue(admin, command("ROTATE").put("terminalId", terminal)
                .put("candidatePublicKey", publicKey(replacement)), granted);
        ObjectNode body = object().put("action", "ROTATE").put("candidateSignature", signature(rotation, replacement));
        body.set("proof", proof(rotation, old));
        request(admin, patch(admin.terminal(terminal)).header("If-Match", granted)
                .contentType("application/json").content(body.toString()), 204);
        assertTrue(detail(admin, terminal).required("offlineDesignated").asBoolean());
        assertTrue(inspector.queryForObject("""
                SELECT previous_offline_designated AND new_offline_designated FROM commerce.pos_audit_event
                WHERE terminal_id = ?::uuid AND action = 'ROTATED'
                """, Boolean.class, terminal));
        check(admin, terminal, issue(admin, command("CHECK").put("terminalId", terminal), null), replacement, 204);
        request(manager, patch(manager.terminal(terminal)).header("If-Match", tag(manager, terminal))
                .contentType("application/json").content(object().put("action", "REVOKE").put("reason", "OTHER").toString()), 204);
        assertFalse(detail(admin, terminal).required("offlineDesignated").asBoolean());
        String another = enroll(admin, keys());
        assertFalse(detail(admin, another).required("offlineDesignated").asBoolean());
    }

    @Test
    void offlineSameTargetAndWithdrawalSerializeWithWaitingRequests() throws Exception {
        Scope admin = scope();
        KeyPair key = keys();
        String first = enroll(admin, key);
        authorize(admin, first, authorizeChallenge(admin, first), key);
        KeyPair other = keys();
        String second = enroll(admin, other);
        authorize(admin, second, authorizeChallenge(admin, second), other);
        String initial = tag(admin, first);
        confirmThenWait(
                () -> offline(admin, first, "OFFLINE_GRANT", initial, 204),
                () -> offline(admin, first, "OFFLINE_GRANT", initial, 412), true);
        assertOfflineState(first, "AUTHORIZED", true, 3);
        String firstCurrent = tag(admin, first);
        String secondCurrent = tag(admin, second);
        offline(admin, second, "OFFLINE_GRANT", secondCurrent, 409);
        confirmThenWait(
                () -> offline(admin, first, "OFFLINE_WITHDRAW", firstCurrent, 204),
                () -> offline(admin, second, "OFFLINE_GRANT", secondCurrent, 204), false);
        assertOfflineState(first, "AUTHORIZED", false, 4);
        assertOfflineState(second, "AUTHORIZED", true, 3);
        offline(admin, first, "OFFLINE_GRANT", firstCurrent, 412);
        offline(admin, first, "OFFLINE_GRANT", tag(admin, first), 409);
        String pending = enroll(admin, keys());
        request(admin, patch(admin.terminal(pending)).header("If-Match", tag(admin, pending))
                .contentType("application/json").content(object().put("action", "REVOKE").put("reason", "OTHER").toString()), 204);
        offline(admin, pending, "OFFLINE_WITHDRAW", tag(admin, pending), 409);
        assertOfflineState(pending, "REVOKED", false, 2);
    }

    @Test
    void offlineGrantAndRevokeSerializeInBothConfirmationOrders() throws Exception {
        for (boolean grantFirst : new boolean[] {true, false}) {
            Scope admin = scope();
            KeyPair key = keys();
            String terminal = enroll(admin, key);
            authorize(admin, terminal, authorizeChallenge(admin, terminal), key);
            String initial = tag(admin, terminal);
            var revoke = object().put("action", "REVOKE").put("reason", "OTHER");
            if (grantFirst) {
                confirmThenWait(
                        () -> offline(admin, terminal, "OFFLINE_GRANT", initial, 204),
                        () -> expect(admin, patch(admin.terminal(terminal)).header("If-Match", initial)
                                .contentType("application/json").content(revoke.toString()), 412, "PRECONDITION_FAILED"), true);
                assertOfflineState(terminal, "AUTHORIZED", true, 3);
                request(admin, patch(admin.terminal(terminal)).header("If-Match", tag(admin, terminal))
                        .contentType("application/json").content(revoke.toString()), 204);
                assertOfflineState(terminal, "REVOKED", false, 4);
            } else {
                confirmThenWait(
                        () -> request(admin, patch(admin.terminal(terminal)).header("If-Match", initial)
                                .contentType("application/json").content(revoke.toString()), 204),
                        () -> offline(admin, terminal, "OFFLINE_GRANT", initial, 412), true);
                offline(admin, terminal, "OFFLINE_GRANT", tag(admin, terminal), 409);
                assertOfflineState(terminal, "REVOKED", false, 3);
            }
        }
    }

    @Test
    void offlineGrantAndRelinkSerializeInBothConfirmationOrders() throws Exception {
        for (boolean grantFirst : new boolean[] {true, false}) {
            Scope admin = scope();
            KeyPair key = keys();
            String terminal = enroll(admin, key);
            authorize(admin, terminal, authorizeChallenge(admin, terminal), key);
            UUID destination = runtimeTx.execute(status -> {
                runtime.queryForList("SELECT set_config('commerce.actor_id', ?, true)", admin.actor().toString());
                runtime.queryForList("SELECT set_config('commerce.tenant_id', ?, true)", admin.tenant().toString());
                runtime.queryForList("SELECT set_config('commerce.store_id', ?, true)", admin.store().toString());
                return UUID.fromString(parse(runtime.queryForObject("""
                        SELECT body FROM commerce.create_cash_register(?, ?, 'RACE2', 'Caja 2', NULL)
                        """, String.class, admin.tenant(), admin.store())).required("id").asText());
            });
            String initial = tag(admin, terminal);
            JsonNode challenge = issue(admin, command("AUTHORIZE").put("terminalId", terminal)
                    .put("cashRegisterId", destination.toString()), initial);
            ObjectNode relink = object().put("action", "AUTHORIZE").put("cashRegisterId", destination.toString());
            relink.set("proof", proof(challenge, key));
            if (grantFirst) {
                confirmThenWait(
                        () -> offline(admin, terminal, "OFFLINE_GRANT", initial, 204),
                        () -> expect(admin, patch(admin.terminal(terminal)).header("If-Match", initial)
                                .contentType("application/json").content(relink.toString()), 412, "PRECONDITION_FAILED"), true);
                expect(admin, patch(admin.terminal(terminal)).header("If-Match", tag(admin, terminal))
                        .contentType("application/json").content(relink.toString()), 409, "POS_PROOF_INVALID");
                assertNull(inspector.queryForObject("SELECT consumed_at FROM commerce.pos_challenge WHERE id = ?::uuid",
                        java.sql.Timestamp.class, challenge.required("challengeId").asText()));
                assertEquals(admin.register().toString(), detail(admin, terminal).required("cashRegisterId").asText());
                assertOfflineState(terminal, "AUTHORIZED", true, 3);
            } else {
                confirmThenWait(
                        () -> request(admin, patch(admin.terminal(terminal)).header("If-Match", initial)
                                .contentType("application/json").content(relink.toString()), 204),
                        () -> offline(admin, terminal, "OFFLINE_GRANT", initial, 412), true);
                assertEquals(destination.toString(), detail(admin, terminal).required("cashRegisterId").asText());
                assertOfflineState(terminal, "AUTHORIZED", false, 3);
                offline(admin, terminal, "OFFLINE_GRANT", tag(admin, terminal), 204);
                assertOfflineState(terminal, "AUTHORIZED", true, 4);
            }
        }
    }

    @Test
    void offlineGrantAndRotationSerializeInBothConfirmationOrders() throws Exception {
        for (boolean grantFirst : new boolean[] {true, false}) {
            Scope admin = scope();
            KeyPair key = keys();
            String terminal = enroll(admin, key);
            authorize(admin, terminal, authorizeChallenge(admin, terminal), key);
            String initial = tag(admin, terminal);
            KeyPair replacement = keys();
            JsonNode challenge = issue(admin, command("ROTATE").put("terminalId", terminal)
                    .put("candidatePublicKey", publicKey(replacement)), initial);
            ObjectNode rotation = object().put("action", "ROTATE").put("candidateSignature", signature(challenge, replacement));
            rotation.set("proof", proof(challenge, key));
            if (grantFirst) {
                confirmThenWait(
                        () -> offline(admin, terminal, "OFFLINE_GRANT", initial, 204),
                        () -> expect(admin, patch(admin.terminal(terminal)).header("If-Match", initial)
                                .contentType("application/json").content(rotation.toString()), 412, "PRECONDITION_FAILED"), true);
                expect(admin, patch(admin.terminal(terminal)).header("If-Match", tag(admin, terminal))
                        .contentType("application/json").content(rotation.toString()), 409, "POS_PROOF_INVALID");
                JsonNode fresh = issue(admin, command("ROTATE").put("terminalId", terminal)
                        .put("candidatePublicKey", publicKey(replacement)), tag(admin, terminal));
                ObjectNode freshRotation = object().put("action", "ROTATE").put("candidateSignature", signature(fresh, replacement));
                freshRotation.set("proof", proof(fresh, key));
                request(admin, patch(admin.terminal(terminal)).header("If-Match", tag(admin, terminal))
                        .contentType("application/json").content(freshRotation.toString()), 204);
                assertOfflineState(terminal, "AUTHORIZED", true, 4);
            } else {
                confirmThenWait(
                        () -> request(admin, patch(admin.terminal(terminal)).header("If-Match", initial)
                                .contentType("application/json").content(rotation.toString()), 204),
                        () -> offline(admin, terminal, "OFFLINE_GRANT", initial, 412), true);
                assertOfflineState(terminal, "AUTHORIZED", false, 3);
                offline(admin, terminal, "OFFLINE_GRANT", tag(admin, terminal), 204);
                assertOfflineState(terminal, "AUTHORIZED", true, 4);
            }
            check(admin, terminal, issue(admin, command("CHECK").put("terminalId", terminal), null), replacement, 204);
        }
    }

    @Test
    void offlineAdminRecoveryInvalidatesOldTag() throws Exception {
        Scope admin = scope();
        Scope another = asMember(admin, null);
        changeFixtureMembership(admin, another.actor(), "ADMIN");
        KeyPair key = keys();
        String terminal = enroll(admin, key);
        authorize(admin, terminal, authorizeChallenge(admin, terminal), key);
        String initial = tag(admin, terminal);
        changeFixtureMembership(another, admin.actor(), "MEMBER");
        offline(admin, terminal, "OFFLINE_GRANT", initial, 404);
        assertOfflineState(terminal, "AUTHORIZED", false, 2);
        changeFixtureMembership(another, admin.actor(), "ADMIN");
        offline(admin, terminal, "OFFLINE_GRANT", initial, 412);
        assertOfflineState(terminal, "AUTHORIZED", false, 2);
        offline(admin, terminal, "OFFLINE_GRANT", tag(admin, terminal), 204);
        assertOfflineState(terminal, "AUTHORIZED", true, 3);
    }

    private static void changeFixtureMembership(Scope admin, UUID target, String role) {
        runtimeTx.executeWithoutResult(status -> {
            runtime.queryForList("SELECT set_config('commerce.actor_id', ?, true)", admin.actor().toString());
            runtime.queryForList("SELECT set_config('commerce.tenant_id', ?, true)", admin.tenant().toString());
            runtime.queryForList("SELECT commerce.assign_membership(?, ?, ?)", admin.tenant(), target, role);
        });
    }

    private static void assertOfflineState(String terminal, String state, boolean designated, int revision) {
        var row = inspector.queryForMap("""
                SELECT state, offline_designated, revision, (SELECT count(*) FROM commerce.pos_audit_event a
                    WHERE a.terminal_id = t.id) AS events FROM commerce.pos_terminal t WHERE id = ?::uuid
                """, terminal);
        assertEquals(state, row.get("state"));
        assertEquals(designated, row.get("offline_designated"));
        assertEquals((long) revision, ((Number) row.get("revision")).longValue());
        assertEquals((long) revision, ((Number) row.get("events")).longValue());
    }

    @FunctionalInterface
    private interface OfflineRaceRequest {
        void execute() throws Exception;
    }

    // Hold the first HTTP transaction through commit until PostgreSQL proves that
    // the second is waiting on it. The second has an independent JDBC connection.
    private static void confirmThenWait(OfflineRaceRequest first, OfflineRaceRequest second,
                                        boolean rejectedSecond) throws Exception {
        var pending = runtimeTx.execute(status -> {
            int holder = runtime.queryForObject("SELECT pg_backend_pid()", Integer.class);
            try {
                first.execute();
                var waiter = new CompletableFuture<Integer>();
                var concurrent = CompletableFuture.runAsync(() -> runtimeTx.executeWithoutResult(waiting -> {
                    waiter.complete(runtime.queryForObject("SELECT pg_backend_pid()", Integer.class));
                    try {
                        second.execute();
                        if (rejectedSecond) waiting.setRollbackOnly();
                    } catch (Exception failure) {
                        throw new IllegalStateException(failure);
                    }
                }));
                waitForBlock(waiter.get(8, TimeUnit.SECONDS), holder);
                return concurrent;
            } catch (Exception failure) {
                throw new IllegalStateException(failure);
            }
        });
        assertNotNull(pending);
        pending.get(10, TimeUnit.SECONDS);
    }

    private static void offline(Scope scope, String terminal, String action, String etag, int expected) throws Exception {
        var req = patch(scope.terminal(terminal)).contentType("application/json")
                .content(object().put("action", action).toString());
        if (etag != null) req.header("If-Match", etag);
        var response = request(scope, req, expected).getResponse();
        if (expected == 204) {
            assertEquals("", response.getContentAsString());
            assertEquals("no-store", response.getHeader("Cache-Control"));
        }
    }

    private static Scope asMember(Scope admin, String assignment) {
        UUID actor = inspector.queryForObject(
                "SELECT commerce.provision_global_user(?, ?)",
                UUID.class, "https://example.test",
                UUID.randomUUID().toString());

        inspector.update("""
                INSERT INTO commerce.tenant_membership
                    (tenant_id,user_id,role,status)
                VALUES (?,?,'MEMBER','ACTIVE')
                """, admin.tenant(), actor);

        if (assignment != null) {
            inspector.update("""
                    INSERT INTO commerce.store_operational_assignment
                        (tenant_id,store_id,user_id,role,status,revision)
                    VALUES (?,?,?,?,'ACTIVE',1)
                    """, admin.tenant(), admin.store(), actor, assignment);
        }

        return new Scope(actor, admin.tenant(), admin.store(),
                admin.register(), session(actor));
    }

    private static Scope scope() {
        UUID actor = inspector.queryForObject("SELECT commerce.provision_global_user(?, ?)", UUID.class,
                "https://example.test", UUID.randomUUID().toString());
        UUID tenant = inspector.queryForObject("SELECT commerce.provision_tenant(?, ?)", UUID.class, "POS test", actor);
        UUID store = UUID.randomUUID();
        UUID register = runtimeTx.execute(status -> {
            runtime.queryForList("SELECT set_config('commerce.actor_id', ?, true)", actor.toString());
            runtime.queryForList("SELECT set_config('commerce.tenant_id', ?, true)", tenant.toString());
            runtime.queryForList("SELECT set_config('commerce.store_id', ?, true)", store.toString());
            runtime.update("INSERT INTO commerce.store (tenant_id, id, code, name) VALUES (?, ?, 'POS', 'POS store')",
                    tenant, store);
            JsonNode result = parse(runtime.queryForObject("""
                    SELECT body FROM commerce.create_cash_register(?, ?, 'POS', 'Caja', NULL)
                    """, String.class, tenant, store));
            return UUID.fromString(result.required("id").asText());
        });
        return new Scope(actor, tenant, store, register, session(actor));
    }

    private static MockHttpSession session(UUID actor) {
        var session = new MockHttpSession(null, createSession(sessions, actor));
        session.setAttribute(BrowserSession.class.getName() + ".expiresAt", Instant.now().plusSeconds(600));
        return session;
    }

    private static <S extends Session> String createSession(SessionRepository<S> repository, UUID actor) {
        S row = repository.createSession();
        row.setAttribute(FindByIndexNameSessionRepository.PRINCIPAL_NAME_INDEX_NAME, actor.toString());
        repository.save(row);
        return row.getId();
    }

    private static Session findSession(SessionRepository<?> repository, String id) {
        return repository.findById(id);
    }

    private static <S extends Session> java.util.function.Supplier<String> staleSave(SessionRepository<S> repository,
            String id) {
        S snapshot = repository.findById(id);
        assertNotNull(snapshot);
        return () -> {
            snapshot.setLastAccessedTime(Instant.now().plusSeconds(1));
            String candidateId = snapshot.changeSessionId();
            repository.save(snapshot);
            return candidateId;
        };
    }

    private static String enroll(Scope scope, KeyPair keys) throws Exception {
        JsonNode challenge = issue(scope, command("ENROLL").put("installationId", UUID.randomUUID().toString())
                .put("name", "Instalación de prueba").put("publicKey", publicKey(keys)), null);
        ObjectNode body = object().put("intentId", challenge.required("intentId").asText());
        body.set("proof", proof(challenge, keys));
        var response = request(scope, post(scope.base() + "/pos-terminals").contentType("application/json")
                .content(body.toString()), 201).getResponse();
        String id = parse(response.getContentAsString(StandardCharsets.UTF_8)).required("id").asText();
        assertEquals(scope.terminal(id), response.getHeader("Location"));
        return id;
    }

    private static JsonNode authorizeChallenge(Scope scope, String terminal) throws Exception {
        return issue(scope, command("AUTHORIZE").put("terminalId", terminal)
                .put("cashRegisterId", scope.register().toString()), tag(scope, terminal));
    }

    private static ObjectNode authorizeBody(Scope scope, JsonNode challenge, KeyPair key) throws Exception {
        ObjectNode change = object().put("action", "AUTHORIZE").put("cashRegisterId", scope.register().toString());
        change.set("proof", proof(challenge, key));
        return change;
    }

    private static void authorize(Scope scope, String terminal, JsonNode challenge, KeyPair key) throws Exception {
        request(scope, patch(scope.terminal(terminal)).header("If-Match", tag(scope, terminal))
                .contentType("application/json").content(authorizeBody(scope, challenge, key).toString()), 204);
    }

    private static void check(Scope scope, String id, JsonNode challenge, KeyPair key, int code) throws Exception {
        request(scope, post(scope.terminal(id) + "/eligibility").contentType("application/json")
                .content(proof(challenge, key).toString()), code);
    }

    private static JsonNode issue(Scope scope, ObjectNode body, String tag) throws Exception {
        var request = post(scope.base() + "/pos-terminal-challenges").contentType("application/json")
                .content(body.toString());
        if (tag != null) {
            request.header("If-Match", tag);
        }
        return parse(request(scope, request, 201).getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private static String tag(Scope scope, String id) throws Exception {
        return request(scope, get(scope.terminal(id)), 200).getResponse().getHeader("ETag");
    }

    private static JsonNode detail(Scope scope, String id) throws Exception {
        return parse(request(scope, get(scope.terminal(id)), 200).getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private static ObjectNode proof(JsonNode challenge, KeyPair keys) throws Exception {
        return object().put("challengeId", challenge.required("challengeId").asText())
                .put("signature", signature(challenge, keys));
    }

    private static String signature(JsonNode challenge, KeyPair keys) throws Exception {
        Signature signer = Signature.getInstance("SHA256withECDSAinP1363Format");
        signer.initSign(keys.getPrivate());
        signer.update(Base64.getUrlDecoder().decode(challenge.required("signingInput").asText()));
        return BASE64.encodeToString(signer.sign());
    }

    private static String signAlteredBytes(JsonNode challenge, KeyPair keys) throws Exception {
        byte[] bytes = Base64.getUrlDecoder().decode(challenge.required("signingInput").asText());
        bytes[bytes.length - 1] ^= 1;
        Signature signer = Signature.getInstance("SHA256withECDSAinP1363Format");
        signer.initSign(keys.getPrivate());
        signer.update(bytes);
        return BASE64.encodeToString(signer.sign());
    }

    private static KeyPair keys() throws Exception {
        KeyPairGenerator gen = KeyPairGenerator.getInstance("EC");
        gen.initialize(new ECGenParameterSpec("secp256r1"));
        return gen.generateKeyPair();
    }

    private static String publicKey(KeyPair pair) {
        var point = ((ECPublicKey) pair.getPublic()).getW();
        byte[] encoded = new byte[65];
        encoded[0] = 4;
        coordinate(point.getAffineX(), encoded, 1);
        coordinate(point.getAffineY(), encoded, 33);
        return BASE64.encodeToString(encoded);
    }

    private static void coordinate(BigInteger coordinate, byte[] encoded, int start) {
        byte[] bytes = coordinate.toByteArray();
        int count = Math.min(32, bytes.length);
        System.arraycopy(bytes, bytes.length - count, encoded, start + 32 - count, count);
    }

    private static MvcResult request(Scope scope, MockHttpServletRequestBuilder builder, int status) throws Exception {
        var response = mvc.perform(builder.principal(scope.actor()::toString).session(scope.session())).andReturn();
        assertEquals(status, response.getResponse().getStatus(), response.getResponse().getContentAsString());
        return response;
    }

    private static void expect(Scope scope, MockHttpServletRequestBuilder builder, int status, String error) throws Exception {
        assertEquals(error, parse(request(scope, builder, status).getResponse().getContentAsString()).required("code").asText());
    }

    private static ObjectNode object() {
        return JSON.createObjectNode();
    }

    private static ObjectNode command(String purpose) {
        return object().put("purpose", purpose);
    }

    private static JsonNode parse(String value) {
        try {
            return JSON.readTree(value);
        } catch (com.fasterxml.jackson.core.JsonProcessingException invalid) {
            throw new AssertionError("Expected JSON response", invalid);
        }
    }
}
