package com.binaydungdung.quickcommerce.inventory;

import com.binaydungdung.quickcommerce.shared.testing.MovableClock;
import com.binaydungdung.quickcommerce.shared.testing.RecordingEventPublisher;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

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
