package com.binaydungdung.quickcommerce.identity.ratelimit;

import java.time.Duration;
import java.util.Objects;

/** At most {@code requests} requests in any {@code period}, for example 10 per 15 minutes. */
public record RateLimit(int requests, Duration period) {

    public RateLimit {
        if (requests < 1) {
            throw new IllegalArgumentException("requests must be at least 1");
        }
        Objects.requireNonNull(period, "period must not be null");
        if (period.toMillis() < 1) {
            throw new IllegalArgumentException("period must be at least 1 ms");
        }
    }
}