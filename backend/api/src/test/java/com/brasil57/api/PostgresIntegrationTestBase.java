package com.brasil57.api;

import com.brasil57.api.security.RateLimitingFilter;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;

public abstract class PostgresIntegrationTestBase {
    private static final String EXTERNAL_DB = System.getenv("BRASIL57_TEST_DATABASE");
    protected static final PostgreSQLContainer<?> POSTGRES;

    static {
        if (EXTERNAL_DB == null || EXTERNAL_DB.isBlank()) {
            POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine")
                    .withDatabaseName("brasil57_test")
                    .withUsername("brasil57_test")
                    .withPassword("disposable-local-test-only")
                    .withCommand("postgres", "-c", "max_connections=300");
            POSTGRES.start();
        } else {
            POSTGRES = null;
        }
    }

    @Autowired(required = false)
    private Flyway flyway;

    @Autowired(required = false)
    private RateLimitingFilter rateLimitingFilter;

    @DynamicPropertySource
    static void registerPostgres(DynamicPropertyRegistry registry) {
        if (EXTERNAL_DB != null && !EXTERNAL_DB.isBlank()) {
            registry.add("brasil57.db.default", () -> EXTERNAL_DB);
        } else {
            registry.add("brasil57.db.default", () ->
                    "Host=" + POSTGRES.getHost()
                            + ";Port=" + POSTGRES.getMappedPort(5432)
                            + ";Database=" + POSTGRES.getDatabaseName()
                            + ";Username=" + POSTGRES.getUsername()
                            + ";Password=" + POSTGRES.getPassword());
        }
        registry.add("brasil57.db.pool-max", () -> "5");
        registry.add("brasil57.db.replica-pool-max", () -> "2");
    }

    @BeforeEach
    void migrateAndReset() {
        if (flyway != null) {
            flyway.migrate();
        }
        if (rateLimitingFilter != null) {
            rateLimitingFilter.resetForTests();
        }
    }
}
