package com.commercesaas.testing;

import java.nio.file.Path;
import java.util.UUID;

import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.MountableFile;

public final class DatabaseRoles {
    public static final String RUNTIME = "commerce_app";
    public static final String MIGRATOR = "commerce_migrator";
    public static final String OPERATOR = "commerce_operator";
    public static final String RUNTIME_PASSWORD = UUID.randomUUID().toString();
    public static final String MIGRATOR_PASSWORD = UUID.randomUUID().toString();
    public static final String OPERATOR_PASSWORD = UUID.randomUUID().toString();

    private DatabaseRoles() {}

    public static PostgreSQLContainer<?> configure(PostgreSQLContainer<?> postgres) {
        return postgres.withEnv("COMMERCE_APP_PASSWORD", RUNTIME_PASSWORD)
                .withEnv("COMMERCE_MIGRATOR_PASSWORD", MIGRATOR_PASSWORD)
                .withEnv("COMMERCE_OPERATOR_PASSWORD", OPERATOR_PASSWORD);
    }

    public static void provision(PostgreSQLContainer<?> postgres) throws Exception {
        postgres.copyFileToContainer(
                MountableFile.forHostPath(Path.of("..", "infra", "provision-db-roles.sql").toAbsolutePath().normalize()),
                "/tmp/provision-commerce.sql");
        var result = postgres.execInContainer("psql", "-X", "-v", "ON_ERROR_STOP=1",
                "-U", postgres.getUsername(), "-d", postgres.getDatabaseName(), "-f", "/tmp/provision-commerce.sql");
        if (result.getExitCode() != 0) {
            throw new IllegalStateException("Test database role provisioning failed at: " + result.getStderr());
        }
    }

    public static DriverManagerDataSource datasource(PostgreSQLContainer<?> postgres, String user, String password) {
        return new DriverManagerDataSource(postgres.getJdbcUrl(), user, password);
    }
}
