package com.binaydungdung.quickcommerce.shared.testing;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * One Postgres container for every test of a module that needs a database. It starts once per test run and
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

    public static String jdbcUrl() {
        return POSTGRES.getJdbcUrl();
    }

    public static String username() {
        return POSTGRES.getUsername();
    }

    public static String password() {
        return POSTGRES.getPassword();
    }

    /**
     * Points the app at the container and migrates the given schemas, in that order. More than one schema needs
     * {@link com.binaydungdung.quickcommerce.shared.persistence.FlywayConfiguration} in the test app, so each schema
     * gets its own Flyway run like in the server.
     */
    public static void register(DynamicPropertyRegistry registry, String... schemas) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.flyway.schemas", () -> String.join(",", schemas));
        if (schemas.length == 1) {
            registry.add("spring.flyway.locations", () -> "classpath:db/migration/" + schemas[0]);
        }
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
    }
}
