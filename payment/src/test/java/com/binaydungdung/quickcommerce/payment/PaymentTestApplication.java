package com.binaydungdung.quickcommerce.payment;

import com.binaydungdung.quickcommerce.shared.domain.events.DomainEventPublisher;
import com.binaydungdung.quickcommerce.shared.testing.MovableClock;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.context.annotation.Bean;

/**
 * A test component, so the scan of another app skips it when an IDE puts this module's test classes on that app's
 * classpath (Maven shares only the testing package).
 */
@TestComponent
@SpringBootApplication
class PaymentTestApplication {

    /** The server defines the app's one Clock. Here it stands still until a test moves it. */
    @Bean
    MovableClock clock() {
        return new MovableClock(TestPayments.NOW);
    }

    @Bean
    MeterRegistry meterRegistry() {
        return new SimpleMeterRegistry();
    }

    /** The server's publisher writes to the messaging outbox. Tests that check events replace this with a mock. */
    @Bean
    DomainEventPublisher domainEventPublisher() {
        return event -> {
        };
    }
}