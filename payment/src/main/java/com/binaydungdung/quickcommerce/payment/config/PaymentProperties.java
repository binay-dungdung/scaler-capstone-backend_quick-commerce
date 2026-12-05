package com.binaydungdung.quickcommerce.payment.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * A payment can be paid for payWithin after it starts. Every interval, the expiry job looks at up to batchSize
 * payments whose time ran out. The webhook secret is shared with the gateway and signs its webhook requests; a request
 * whose timestamp is further than webhookTolerance from our clock is refused.
 */
@ConfigurationProperties("payment")
public record PaymentProperties(Duration payWithin, Expiry expiry, Gateway gateway) {

    public PaymentProperties {
        payWithin = payWithin == null ? Duration.ofMinutes(10) : payWithin;
        expiry = expiry == null ? new Expiry(null, null) : expiry;
        if (gateway == null) {
            throw new IllegalArgumentException("payment.gateway.webhook-secret must be set");
        }
        if (payWithin.compareTo(Duration.ofMinutes(1)) < 0 || payWithin.compareTo(Duration.ofHours(1)) > 0) {
            throw new IllegalArgumentException("payment.pay-within must be between a minute and an hour");
        }
    }

    public record Expiry(Duration interval, Integer batchSize) {

        public Expiry {
            interval = interval == null ? Duration.ofSeconds(30) : interval;
            batchSize = batchSize == null ? 100 : batchSize;
            if (interval.isNegative() || interval.isZero()) {
                throw new IllegalArgumentException("payment.expiry.interval must be positive");
            }
            if (batchSize < 1) {
                throw new IllegalArgumentException("payment.expiry.batch-size must be at least 1");
            }
        }
    }

    /** The secret must be at least 32 characters, so that it cannot be guessed. */
    public record Gateway(String webhookSecret, Duration webhookTolerance) {

        public static final int MIN_SECRET_LENGTH = 32;

        public Gateway {
            webhookTolerance = webhookTolerance == null ? Duration.ofMinutes(5) : webhookTolerance;
            if (webhookSecret == null || webhookSecret.length() < MIN_SECRET_LENGTH) {
                throw new IllegalArgumentException("payment.gateway.webhook-secret must have at least "
                        + MIN_SECRET_LENGTH + " characters");
            }
            if (webhookTolerance.isNegative() || webhookTolerance.isZero()
                    || webhookTolerance.compareTo(Duration.ofMinutes(15)) > 0) {
                throw new IllegalArgumentException(
                        "payment.gateway.webhook-tolerance must be more than zero and at most 15 minutes");
            }
        }
    }
}