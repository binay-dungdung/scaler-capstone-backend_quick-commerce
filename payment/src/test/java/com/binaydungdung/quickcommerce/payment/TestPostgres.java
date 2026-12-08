package com.binaydungdung.quickcommerce.payment;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * One Postgres container for every payment test that needs a database, started once per test run. The tests share
 * one app context, and with it the gateways' circuit breakers, so a circuit opens only after 100 failures in a row:
 * failures one test causes never open it for the next. PaymentFailoverDatabaseTest sets its own lower number.
 */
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
        registry.add("spring.flyway.schemas", () -> "payment");
        registry.add("spring.flyway.locations", () -> "classpath:db/migration/payment");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "validate");
        registry.add("payment.new-payments-gateway", () -> "SIMULATED");
        registry.add("payment.simulated.enabled", () -> "true");
        registry.add("payment.simulated.webhook-secret", () -> TestPayments.WEBHOOK_SECRET);
        registry.add("payment.circuit-breaker.failures-to-open", () -> "100");
    }
}