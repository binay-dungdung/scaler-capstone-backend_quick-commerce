package com.binaydungdung.quickcommerce.liveupdates.controllers;

import com.binaydungdung.quickcommerce.liveupdates.configs.LiveUpdatesProperties;
import com.binaydungdung.quickcommerce.liveupdates.services.LiveStreams;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.test.web.servlet.MvcResult;

import java.io.UnsupportedEncodingException;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

/**
 * The real streams for controller tests, with at most two streams per account, and helpers to read what a client got.
 * MockMvc keeps everything written to a stream in the response, so a test waits until the text it expects is there.
 * The tests turn off Spring Boot's printing of responses, which reads a stream's headers while a sender thread may be
 * writing them.
 */
@TestConfiguration
class TestStreams {

    @Bean
    LiveStreams liveStreams(Clock clock, MeterRegistry meters) {
        return new LiveStreams(new LiveUpdatesProperties(Duration.ofSeconds(15), Duration.ofMinutes(30), 100, 2, 100,
                2, Duration.ofSeconds(3)), clock, meters);
    }

    static Authentication caller(UUID accountId) {
        return new UsernamePasswordAuthenticationToken(accountId.toString(), null, List.of());
    }

    static String received(MvcResult result) throws UnsupportedEncodingException {
        return result.getResponse().getContentAsString();
    }
}
