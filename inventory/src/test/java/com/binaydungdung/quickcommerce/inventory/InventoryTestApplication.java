package com.binaydungdung.quickcommerce.inventory;

import com.binaydungdung.quickcommerce.shared.testing.MovableClock;
import com.binaydungdung.quickcommerce.shared.testing.RecordingEventPublisher;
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
class InventoryTestApplication {

    /** The server defines the app's one Clock. Here it stands still until a test moves it. */
    @Bean
    MovableClock clock() {
        return new MovableClock(TestInventory.NOW);
    }

    @Bean
    MeterRegistry meterRegistry() {
        return new SimpleMeterRegistry();
    }

    /** The server's publisher writes to the messaging outbox, which the inventory module does not have. */
    @Bean
    RecordingEventPublisher domainEventPublisher() {
        return new RecordingEventPublisher();
    }
}
