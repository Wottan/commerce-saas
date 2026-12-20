package com.commercesaas.bootstrap.infrastructure;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import com.commercesaas.CommerceSaasApplication;
import com.commercesaas.testing.DatabaseRoles;
import org.junit.jupiter.api.BeforeAll;
import com.github.dockerjava.api.model.ExposedPort;
import com.github.dockerjava.api.model.PortBinding;
import com.github.dockerjava.api.model.Ports;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.session.Session;
import org.springframework.session.SessionRepository;
import org.springframework.session.jdbc.JdbcIndexedSessionRepository;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Testcontainers
class FlywayStartupIT {

    @Container
    private static final PostgreSQLContainer<?> POSTGRES = DatabaseRoles.configure(new PostgreSQLContainer<>(
            DockerImageName.parse(System.getProperty("postgres.test.image", "postgres@sha256:e7642ac3e515e24afb33f63eb6a21f3326e4c0ae6110129f5ef206ee48502c93"))
                    .asCompatibleSubstituteFor("postgres"))
            .withPassword(UUID.randomUUID().toString())
            .withCreateContainerCmdModifier(command -> command.getHostConfig().withPortBindings(
                    new PortBinding(Ports.Binding.bindIpAndPort("127.0.0.1", 0), ExposedPort.tcp(5432))
            )));

    @BeforeAll
    static void provisionDatabaseRoles() throws Exception {
        DatabaseRoles.provision(POSTGRES);
    }

    @Test
    void migratesFreshDatabaseAndKeepsTheSameRecordOnRestart() throws Exception {
        MigrationRecord first;
        try (ConfigurableApplicationContext context = startApplication()) {
            first = migrationRecord(migrationJdbc());
        }
        try (ConfigurableApplicationContext context = startApplication()) {
            assertEquals(first, migrationRecord(migrationJdbc()));
            verifiesJdbcIdleExpiry(context.getBean(JdbcIndexedSessionRepository.class));
            verifiesDatabaseRecovery(context);
        }
    }

    private <S extends Session> void verifiesJdbcIdleExpiry(SessionRepository<S> repository) {
        S session = repository.createSession();
        assertEquals(Duration.ofMinutes(30), session.getMaxInactiveInterval());
        repository.save(session);
        assertNotNull(repository.findById(session.getId()));

        session = repository.findById(session.getId());
        session.setLastAccessedTime(Instant.now().minus(Duration.ofMinutes(31)));
        repository.save(session);
        assertNull(repository.findById(session.getId()));
    }

    private void verifiesDatabaseRecovery(ConfigurableApplicationContext context) throws Exception {
        int port = context.getEnvironment().getRequiredProperty("local.server.port", Integer.class);
        try (HttpClient http = HttpClient.newHttpClient()) {
            assertHealth(http, port, "/api/health", 200, "UP");

            var docker = DockerClientFactory.instance().client();
            docker.pauseContainerCmd(POSTGRES.getContainerId()).exec();
            try {
                assertHealth(http, port, "/api/health/live", 200, "UP");
                assertHealth(http, port, "/api/health", 503, "DOWN");
                var auth = request(http, port, "/api/auth/session");
                assertEquals(503, auth.statusCode());
                assertEquals("{\"code\":\"AUTH_UNAVAILABLE\"}", auth.body());
                var tenant = request(http, port, "/api/tenants");
                assertEquals(503, tenant.statusCode());
                assertEquals("{\"code\":\"AUTH_UNAVAILABLE\"}", tenant.body());
            } finally {
                docker.unpauseContainerCmd(POSTGRES.getContainerId()).exec();
            }

            HttpResponse<String> readiness;
            Instant deadline = Instant.now().plusSeconds(15);
            do {
                readiness = request(http, port, "/api/health");
                if (readiness.statusCode() == 200) {
                    break;
                }
                Thread.sleep(250);
            } while (Instant.now().isBefore(deadline));

            assertHealth(readiness, 200, "UP");
        }
    }

    private void assertHealth(HttpClient http, int port, String path, int code, String status) throws Exception {
        assertHealth(request(http, port, path), code, status);
    }

    private HttpResponse<String> request(HttpClient http, int port, String path) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .header("Cookie", "__Host-commerce_session=c3ludGhldGlj")
                .timeout(Duration.ofSeconds(10))
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    private void assertHealth(HttpResponse<String> response, int code, String status) {
        assertEquals(code, response.statusCode());
        assertEquals("no-store", response.headers().firstValue("Cache-Control").orElseThrow());
        assertEquals("{\"status\":\"" + status + "\"}", response.body());
    }

    private ConfigurableApplicationContext startApplication() {
        return new SpringApplicationBuilder(CommerceSaasApplication.class).run(
                "--server.port=0",
                "--spring.datasource.url=" + POSTGRES.getJdbcUrl(),
                "--spring.datasource.username=" + DatabaseRoles.RUNTIME,
                "--spring.datasource.password=" + DatabaseRoles.RUNTIME_PASSWORD,
                "--spring.flyway.url=" + POSTGRES.getJdbcUrl(),
                "--spring.flyway.user=" + DatabaseRoles.MIGRATOR,
                "--spring.flyway.password=" + DatabaseRoles.MIGRATOR_PASSWORD
        );
    }

    private JdbcTemplate migrationJdbc() {
        return new JdbcTemplate(DatabaseRoles.datasource(POSTGRES, DatabaseRoles.MIGRATOR,
                DatabaseRoles.MIGRATOR_PASSWORD));
    }

    private MigrationRecord migrationRecord(JdbcTemplate jdbc) {
        assertEquals("commerce", jdbc.queryForObject("""
                SELECT schema_name FROM information_schema.schemata WHERE schema_name = 'commerce'
                """, String.class));

        return jdbc.query("""
                SELECT version, success, checksum, installed_rank, installed_on
                FROM public.flyway_schema_history
                WHERE version = '1'
                """, rows -> {
            assertTrue(rows.next(), "Flyway must record V1");
            assertEquals("1", rows.getString("version"));
            assertTrue(rows.getBoolean("success"));
            Integer checksum = rows.getObject("checksum", Integer.class);
            assertNotNull(checksum);
            MigrationRecord record = new MigrationRecord(checksum, rows.getInt("installed_rank"),
                    rows.getTimestamp("installed_on").toInstant());
            assertFalse(rows.next(), "V1 must be recorded exactly once");
            return record;
        });
    }

    private record MigrationRecord(int checksum, int installedRank, Instant installedOn) {}
}
