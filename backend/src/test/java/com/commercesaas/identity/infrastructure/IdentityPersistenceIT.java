package com.commercesaas.identity.infrastructure;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import com.github.dockerjava.api.model.ExposedPort;
import com.github.dockerjava.api.model.PortBinding;
import com.github.dockerjava.api.model.Ports;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Testcontainers
class IdentityPersistenceIT {

    private static final String ISSUER = "https://id.example.test/realms/commerce";

    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(
            DockerImageName.parse(System.getProperty("postgres.test.image", "postgres:16-alpine"))
                    .asCompatibleSubstituteFor("postgres"))
            .withPassword(UUID.randomUUID().toString())
            .withCreateContainerCmdModifier(command -> command.getHostConfig().withPortBindings(
                    new PortBinding(Ports.Binding.bindIpAndPort("127.0.0.1", 0), ExposedPort.tcp(5432))
            ));

    private static JdbcTemplate jdbc;
    private static JdbcGlobalIdentities identities;

    @BeforeAll
    static void migrate() {
        var datasource = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        Flyway.configure().dataSource(datasource).defaultSchema("public").schemas("public")
                .createSchemas(false).load().migrate();
        jdbc = new JdbcTemplate(datasource);
        jdbc.setQueryTimeout(10);
        identities = new JdbcGlobalIdentities(jdbc);
    }

    @Test
    void issuerAndSubjectCompareExactlyAndUnknownUsersAreRejected() {
        assertEquals(Optional.empty(), identities.findActive(ISSUER, "ExactSub"));

        UUID userId = provision(ISSUER, "ExactSub");
        assertEquals(userId, provision(ISSUER, "ExactSub"));
        assertEquals(Optional.of(userId), identities.findActive(ISSUER, "ExactSub"));
        assertEquals(Optional.empty(), identities.findActive(ISSUER, "exactsub"));
        assertEquals(Optional.empty(), identities.findActive(ISSUER + "/", "ExactSub"));
        assertNotEquals(userId, provision(ISSUER, "exactsub"));
        assertNotEquals(userId, provision(ISSUER + "/", "ExactSub"));
    }

    @Test
    void concurrentProvisioningCreatesOneBindingAndOneAuditEntry() throws Exception {
        var start = new CyclicBarrier(2);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = executor.submit(() -> {
                start.await(10, TimeUnit.SECONDS);
                return provision(ISSUER, "concurrent");
            });
            var second = executor.submit(() -> {
                start.await(10, TimeUnit.SECONDS);
                return provision(ISSUER, "concurrent");
            });

            UUID id = first.get(15, TimeUnit.SECONDS);
            assertEquals(id, second.get(15, TimeUnit.SECONDS));
            assertEquals(Optional.of(id), identities.findActive(ISSUER, "concurrent"));
            assertEquals(1L, jdbc.queryForObject("""
                    SELECT count(*) FROM commerce.identity_audit WHERE user_id = ? AND action = 'PROVISIONED'
                    """, Long.class, id));
        }
    }

    @Test
    void suspensionDeniesExistingIdentityAndProvisioningRetryDoesNotReactivateIt() {
        UUID userId = provision(ISSUER, "suspended");
        assertTrue(identities.isActive(userId));
        assertTrue(Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT commerce.suspend_global_user(?)", Boolean.class, userId)));

        assertEquals(Optional.empty(), identities.findActive(ISSUER, "suspended"));
        assertFalse(identities.isActive(userId));
        assertEquals(userId, provision(ISSUER, "suspended"));
        assertFalse(identities.isActive(userId));
        assertEquals(Boolean.FALSE, jdbc.queryForObject(
                "SELECT commerce.suspend_global_user(?)", Boolean.class, userId));
        assertEquals(1L, jdbc.queryForObject("""
                SELECT count(*) FROM commerce.identity_audit
                WHERE user_id = ? AND action = 'SUSPENDED' AND operator_name = SESSION_USER
                """, Long.class, userId));
    }

    private UUID provision(String issuer, String subject) {
        return jdbc.queryForObject("SELECT commerce.provision_global_user(?, ?)", UUID.class, issuer, subject);
    }
}
