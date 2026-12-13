package com.binaydungdung.quickcommerce.catalog;

import com.binaydungdung.quickcommerce.shared.testing.RecordingEventPublisher;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

import java.time.Clock;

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
