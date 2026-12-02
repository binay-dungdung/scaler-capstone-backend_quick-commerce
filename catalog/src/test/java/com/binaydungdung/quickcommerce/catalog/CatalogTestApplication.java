package com.binaydungdung.quickcommerce.catalog;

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
}