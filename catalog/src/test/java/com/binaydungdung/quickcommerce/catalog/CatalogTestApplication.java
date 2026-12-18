package com.binaydungdung.quickcommerce.catalog;

import com.binaydungdung.quickcommerce.shared.testing.RecordingEventPublisher;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.context.annotation.Bean;

import java.time.Clock;

/**
 * A test component, so the scan of another app skips it when an IDE puts this module's test classes on that app's
 * classpath (Maven shares only the testing package).
 */
@TestComponent
@SpringBootApplication
class CatalogTestApplication {

    /** The server defines the app's one Clock; tests that need a fixed time replace this one. */
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    /** The server's publisher writes to the messaging outbox, which the catalog module does not have. */
    @Bean
    RecordingEventPublisher domainEventPublisher() {
        return new RecordingEventPublisher();
    }
}
