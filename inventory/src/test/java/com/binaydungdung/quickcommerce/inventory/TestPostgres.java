package com.binaydungdung.quickcommerce.inventory;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.containers.PostgreSQLContainer;

/** One Postgres container for every inventory test that needs a database, started once per test run. */
public final class TestPostgres {

    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    static {
        POSTGRES.start();
    }

    private TestPostgres() {
    }

    public static void register(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.flyway.schemas", () -> "inventory");
        registry.add("spring.flyway.locations", () -> "classpath:db/migration/inventory");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
    }
}