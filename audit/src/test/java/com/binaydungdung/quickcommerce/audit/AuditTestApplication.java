package com.binaydungdung.quickcommerce.audit;

import com.binaydungdung.quickcommerce.messaging.api.DeadLetterService;
import com.binaydungdung.quickcommerce.messaging.api.EventReader;
import com.binaydungdung.quickcommerce.messaging.services.EventJson;
import com.binaydungdung.quickcommerce.shared.testing.MovableClock;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.mockito.Mockito;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.context.annotation.Bean;

import java.time.Instant;

/**
 * The audit module with a real database and Kafka. The messaging module's reader is real, so a test sends a record
 * the way the outbox relay does; its dead letters are a mock, since nothing here is meant to fail for good.
 * A test component, so the scan of another app skips it when an IDE puts this module's test classes on that app's
 * classpath (Maven shares only the testing package).
 */
@TestComponent
@SpringBootApplication
class AuditTestApplication {

    static final Instant NOW = Instant.parse("2026-12-12T10:00:00Z");

    /** The server defines the app's one Clock. Here it stands still until a test moves it. */
    @Bean
    MovableClock clock() {
        return new MovableClock(NOW);
    }

    @Bean
    MeterRegistry meterRegistry() {
        return new SimpleMeterRegistry();
    }

    @Bean
    EventJson eventJson(ObjectMapper objectMapper) {
        return new EventJson(objectMapper);
    }

    @Bean
    EventReader eventReader(EventJson eventJson) {
        return new EventReader(eventJson.mapper());
    }

    @Bean
    DeadLetterService deadLetterService() {
        return Mockito.mock(DeadLetterService.class);
    }
}
