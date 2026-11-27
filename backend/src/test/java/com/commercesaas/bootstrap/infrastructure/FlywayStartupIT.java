package com.commercesaas.bootstrap.infrastructure;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import com.commercesaas.CommerceSaasApplication;
import com.github.dockerjava.api.model.ExposedPort;
import com.github.dockerjava.api.model.PortBinding;
import com.github.dockerjava.api.model.Ports;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Testcontainers
class FlywayStartupIT {

    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>(
            DockerImageName.parse(System.getProperty("postgres.test.image", "postgres:16-alpine"))
                    .asCompatibleSubstituteFor("postgres"))
            .withPassword(UUID.randomUUID().toString())
            .withCreateContainerCmdModifier(command -> command.getHostConfig().withPortBindings(
                    new PortBinding(Ports.Binding.bindIpAndPort("127.0.0.1", 0), ExposedPort.tcp(5432))
            ));

    @Test
    void migratesFreshDatabaseAndKeepsTheSameRecordOnRestart() throws Exception {
        MigrationRecord first;
        try (ConfigurableApplicationContext context = startApplication()) {
            first = migrationRecord(context.getBean(JdbcTemplate.class));
        }
        try (ConfigurableApplicationContext context = startApplication()) {
            assertEquals(first, migrationRecord(context.getBean(JdbcTemplate.class)));
            verifiesDatabaseRecovery(context);
        }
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
                "--spring.datasource.username=" + POSTGRES.getUsername(),
                "--spring.datasource.password=" + POSTGRES.getPassword()
        );
    }

    private MigrationRecord migrationRecord(JdbcTemplate jdbc) {
        assertEquals("commerce", jdbc.queryForObject("""
                SELECT schema_name FROM information_schema.schemata WHERE schema_name = 'commerce'
                """, String.class));

        return jdbc.query("""
                SELECT version, success, checksum, installed_rank, installed_on
                FROM public.flyway_schema_history
                ORDER BY installed_rank
                """, rows -> {
            assertTrue(rows.next(), "Flyway must record V1");
            assertEquals("1", rows.getString("version"));
            assertTrue(rows.getBoolean("success"));
            Integer checksum = rows.getObject("checksum", Integer.class);
            assertNotNull(checksum);
            MigrationRecord record = new MigrationRecord(checksum, rows.getInt("installed_rank"),
                    rows.getTimestamp("installed_on").toInstant());
            assertFalse(rows.next(), "V1 must be the only recorded migration");
            return record;
        });
    }

    private record MigrationRecord(int checksum, int installedRank, Instant installedOn) {}
}
