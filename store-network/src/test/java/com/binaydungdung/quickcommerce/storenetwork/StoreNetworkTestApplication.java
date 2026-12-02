package com.binaydungdung.quickcommerce.storenetwork;

import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

import java.time.Clock;

@SpringBootApplication
class StoreNetworkTestApplication {

    /** The server defines the app's one Clock; tests that need a fixed time replace this one. */
    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}