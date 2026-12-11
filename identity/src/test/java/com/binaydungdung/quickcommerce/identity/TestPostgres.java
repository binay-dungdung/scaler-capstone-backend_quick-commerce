package com.binaydungdung.quickcommerce.identity;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * One Postgres container for every identity test that needs a database. It starts once per test run and
 * Testcontainers stops it when the JVM exits. Spring keeps one app context per test setup, each with its own
 * connection pool, so the container allows more connections than Postgres' default of 100.
 */
public final class TestPostgres {

    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withCommand("postgres", "-c", "max_connections=300");

    static {
        POSTGRES.start();
    }

    private TestPostgres() {
    }

    public static void register(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.flyway.schemas", () -> "identity");
        registry.add("spring.flyway.locations", () -> "classpath:db/migration/identity");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
    }
}