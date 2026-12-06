package com.binaydungdung.quickcommerce.payment.config;

import com.binaydungdung.quickcommerce.payment.api.GatewayName;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.net.URI;
import java.time.Duration;

/**
 * A payment can be paid for payWithin after it starts. Every interval, the expiry job looks at up to batchSize
 * payments whose time ran out. Each gateway is turned on by its own enabled flag, and newPaymentsGateway names the one
 * that opens new payments, which must be turned on. A gateway that is turned on needs all of its secrets, so the app
 * does not start with one missing.
 */
@ConfigurationProperties("payment")
public record PaymentProperties(Duration payWithin, Expiry expiry, GatewayName newPaymentsGateway,
                                Simulated simulated, Razorpay razorpay) {

    /** Webhook secrets must be at least this long, so that they cannot be guessed. */
    public static final int MIN_SECRET_LENGTH = 32;

    public PaymentProperties {
        payWithin = payWithin == null ? Duration.ofMinutes(10) : payWithin;
        expiry = expiry == null ? new Expiry(null, null) : expiry;
        simulated = simulated == null ? new Simulated(false, null, null) : simulated;
        razorpay = razorpay == null ? new Razorpay(false, null, null, null, null, null, null) : razorpay;
        if (payWithin.compareTo(Duration.ofMinutes(1)) < 0 || payWithin.compareTo(Duration.ofHours(1)) > 0) {
            throw new IllegalArgumentException("payment.pay-within must be between a minute and an hour");
        }
        if (newPaymentsGateway == null) {
            throw new IllegalArgumentException("payment.new-payments-gateway must be set");
        }
        boolean turnedOn = switch (newPaymentsGateway) {
            case SIMULATED -> simulated.enabled();
            case RAZORPAY -> razorpay.enabled();
        };
        if (!turnedOn) {
            throw new IllegalArgumentException("payment.new-payments-gateway is " + newPaymentsGateway
                    + ", which is not turned on");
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

    /**
     * The simulated gateway signs "timestamp.body" with the webhook secret; a request whose timestamp is further than
     * webhookTolerance from our clock is refused.
     */
    public record Simulated(boolean enabled, String webhookSecret, Duration webhookTolerance) {

        public Simulated {
            webhookTolerance = webhookTolerance == null ? Duration.ofMinutes(5) : webhookTolerance;
            if (enabled) {
                requireSecret(webhookSecret, "payment.simulated.webhook-secret");
                if (webhookTolerance.isNegative() || webhookTolerance.isZero()
                        || webhookTolerance.compareTo(Duration.ofMinutes(15)) > 0) {
                    throw new IllegalArgumentException(
                            "payment.simulated.webhook-tolerance must be more than zero and at most 15 minutes");
                }
            }
        }

        /** The webhook secret is left out, so that it never reaches a log. */
        @Override
        public String toString() {
            return "Simulated[enabled=" + enabled + ", webhookTolerance=" + webhookTolerance + "]";
        }
    }

    /**
     * Razorpay's API keys come from its dashboard: the key id starts with rzp_test_ in test mode and rzp_live_ in live
     * mode. The webhook secret is the one typed in when the webhook was added in the dashboard.
     */
    public record Razorpay(boolean enabled, URI baseUrl, String keyId, String keySecret, String webhookSecret,
                           Duration connectTimeout, Duration readTimeout) {

        public Razorpay {
            baseUrl = baseUrl == null ? URI.create("https://api.razorpay.com") : baseUrl;
            connectTimeout = connectTimeout == null ? Duration.ofSeconds(2) : connectTimeout;
            readTimeout = readTimeout == null ? Duration.ofSeconds(10) : readTimeout;
            if (enabled) {
                if (keyId == null || !(keyId.startsWith("rzp_test_") || keyId.startsWith("rzp_live_"))) {
                    throw new IllegalArgumentException(
                            "payment.razorpay.key-id must be set and start with rzp_test_ or rzp_live_");
                }
                if (keySecret == null || keySecret.isBlank()) {
                    throw new IllegalArgumentException("payment.razorpay.key-secret must be set");
                }
                requireSecret(webhookSecret, "payment.razorpay.webhook-secret");
                requireTimeout(connectTimeout, "payment.razorpay.connect-timeout");
                requireTimeout(readTimeout, "payment.razorpay.read-timeout");
            }
        }

        /** The key secret is left out, so that it never reaches a log. */
        @Override
        public String toString() {
            return "Razorpay[enabled=" + enabled + ", baseUrl=" + baseUrl + ", keyId=" + keyId + "]";
        }
    }

    private static void requireSecret(String secret, String name) {
        if (secret == null || secret.length() < MIN_SECRET_LENGTH) {
            throw new IllegalArgumentException(name + " must have at least " + MIN_SECRET_LENGTH + " characters");
        }
    }

    private static void requireTimeout(Duration timeout, String name) {
        if (timeout.isNegative() || timeout.isZero() || timeout.compareTo(Duration.ofSeconds(30)) > 0) {
            throw new IllegalArgumentException(name + " must be more than zero and at most 30 seconds");
        }
    }
}