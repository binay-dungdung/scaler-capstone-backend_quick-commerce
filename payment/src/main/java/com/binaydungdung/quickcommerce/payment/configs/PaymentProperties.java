package com.binaydungdung.quickcommerce.payment.configs;

import com.binaydungdung.quickcommerce.payment.api.GatewayName;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.net.URI;
import java.time.Duration;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/**
 * A payment can be paid for payWithin after it starts. Every interval, the expiry job looks at up to batchSize
 * payments whose time ran out. Each gateway is turned on by its own enabled flag, and newPaymentsGateway names the one
 * that opens new payments, which must be turned on. fallbackGateways, in order, open new payments when that one
 * cannot: each must be turned on and be named once. A gateway that is turned on needs all of its secrets, so the app
 * does not start with one missing.
 */
@ConfigurationProperties("payment")
public record PaymentProperties(Duration payWithin, Expiry expiry, GatewayName newPaymentsGateway,
                                List<GatewayName> fallbackGateways, CircuitBreaker circuitBreaker,
                                Simulated simulated, Razorpay razorpay, Stripe stripe) {

    /** Webhook secrets must be at least this long, so that they cannot be guessed. */
    public static final int MIN_SECRET_LENGTH = 32;

    public PaymentProperties {
        payWithin = payWithin == null ? Duration.ofMinutes(10) : payWithin;
        expiry = expiry == null ? new Expiry(null, null) : expiry;
        fallbackGateways = fallbackGateways == null ? List.of() : List.copyOf(fallbackGateways);
        circuitBreaker = circuitBreaker == null ? new CircuitBreaker(null, null) : circuitBreaker;
        simulated = simulated == null ? new Simulated(false, null, null) : simulated;
        razorpay = razorpay == null ? new Razorpay(false, null, null, null, null, null, null) : razorpay;
        stripe = stripe == null ? new Stripe(false, null, null, null, null, null, null, null, null) : stripe;
        if (payWithin.compareTo(Duration.ofMinutes(1)) < 0 || payWithin.compareTo(Duration.ofHours(1)) > 0) {
            throw new IllegalArgumentException("payment.pay-within must be between a minute and an hour");
        }
        if (newPaymentsGateway == null) {
            throw new IllegalArgumentException("payment.new-payments-gateway must be set");
        }
        if (!isTurnedOn(newPaymentsGateway, simulated, razorpay, stripe)) {
            throw new IllegalArgumentException("payment.new-payments-gateway is " + newPaymentsGateway
                    + ", which is not turned on");
        }
        Set<GatewayName> named = EnumSet.of(newPaymentsGateway);
        for (GatewayName fallback : fallbackGateways) {
            if (!named.add(fallback)) {
                throw new IllegalArgumentException("payment.fallback-gateways names " + fallback
                        + ", which is already the gateway for new payments or named before");
            }
            if (!isTurnedOn(fallback, simulated, razorpay, stripe)) {
                throw new IllegalArgumentException("payment.fallback-gateways names " + fallback
                        + ", which is not turned on");
            }
        }
        boolean liveKeys = (razorpay.enabled() && razorpay.keyId().startsWith("rzp_live_"))
                || (stripe.enabled() && !stripe.testMode());
        if (liveKeys && fallbackGateways.contains(GatewayName.SIMULATED)) {
            throw new IllegalArgumentException(
                    "payment.fallback-gateways cannot name SIMULATED while a gateway uses live keys: customers "
                            + "would get orders without paying");
        }
    }

    /** The gateways to try for a new payment, in order: the one for new payments, then the fallbacks. */
    public List<GatewayName> gatewaysForNewPayments() {
        return Stream.concat(Stream.of(newPaymentsGateway), fallbackGateways.stream()).toList();
    }

    public boolean isTurnedOn(GatewayName gateway) {
        return isTurnedOn(gateway, simulated, razorpay, stripe);
    }

    /**
     * The key the app opens the gateway's checkout screen with: Razorpay's key id or Stripe's publishable key. Both are
     * meant to be public. The simulated gateway has none, and neither has a gateway that is turned off.
     */
    public String publicKey(GatewayName gateway) {
        return switch (gateway) {
            case SIMULATED -> null;
            case RAZORPAY -> razorpay.enabled() ? razorpay.keyId() : null;
            case STRIPE -> stripe.enabled() ? stripe.publishableKey() : null;
        };
    }

    private static boolean isTurnedOn(GatewayName gateway, Simulated simulated, Razorpay razorpay, Stripe stripe) {
        return switch (gateway) {
            case SIMULATED -> simulated.enabled();
            case RAZORPAY -> razorpay.enabled();
            case STRIPE -> stripe.enabled();
        };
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
     * A gateway's circuit opens after failuresToOpen failed calls in a row, and no call is made to it for openFor;
     * then one trial call decides whether it closes.
     */
    public record CircuitBreaker(Integer failuresToOpen, Duration openFor) {

        public CircuitBreaker {
            failuresToOpen = failuresToOpen == null ? 5 : failuresToOpen;
            openFor = openFor == null ? Duration.ofSeconds(30) : openFor;
            if (failuresToOpen < 1 || failuresToOpen > 100) {
                throw new IllegalArgumentException("payment.circuit-breaker.failures-to-open must be from 1 to 100");
            }
            if (openFor.compareTo(Duration.ofSeconds(1)) < 0 || openFor.compareTo(Duration.ofMinutes(10)) > 0) {
                throw new IllegalArgumentException(
                        "payment.circuit-breaker.open-for must be from a second to 10 minutes");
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

    /**
     * Stripe's secret key comes from its dashboard (Developers, API keys): it starts with sk_test_ in test mode and
     * sk_live_ in live mode, or rk_test_ and rk_live_ for a restricted key, which is the safer choice since it can be
     * limited to PaymentIntents. A sandbox made with the Stripe CLI's "stripe sandbox create", which needs no Stripe
     * account yet, gives a restricted test key starting with rkcs_test_. The publishable key, on the same page, is the one the app opens Stripe's checkout
     * screen with: it starts with pk_test_ or pk_live_, in the same mode as the secret key. The webhook secret, starting
     * with whsec_, is shown on the webhook's page in the dashboard. Every request asks for apiVersion, so that the
     * answers keep their shape when the account's default version moves; the webhook in the dashboard is set to the
     * same version, so that events have the same shape too. Stripe signs "timestamp.body", and a request whose timestamp is further than webhookTolerance from our clock is
     * refused, as Stripe's own libraries do.
     */
    public record Stripe(boolean enabled, URI baseUrl, String secretKey, String publishableKey, String webhookSecret,
                         String apiVersion, Duration webhookTolerance, Duration connectTimeout,
                         Duration readTimeout) {

        public static final String API_VERSION = "2026-11-18.endive";

        public Stripe {
            baseUrl = baseUrl == null ? URI.create("https://api.stripe.com") : baseUrl;
            apiVersion = apiVersion == null || apiVersion.isBlank() ? API_VERSION : apiVersion.strip();
            webhookTolerance = webhookTolerance == null ? Duration.ofMinutes(5) : webhookTolerance;
            connectTimeout = connectTimeout == null ? Duration.ofSeconds(2) : connectTimeout;
            readTimeout = readTimeout == null ? Duration.ofSeconds(10) : readTimeout;
            if (enabled) {
                if (secretKey == null || !(secretKey.startsWith("sk_test_") || secretKey.startsWith("sk_live_")
                        || secretKey.startsWith("rk_test_") || secretKey.startsWith("rk_live_")
                        || secretKey.startsWith("rkcs_test_"))) {
                    throw new IllegalArgumentException("payment.stripe.secret-key must be set and start with "
                            + "sk_test_, sk_live_, rk_test_, rk_live_ or rkcs_test_");
                }
                String publishablePrefix = secretKey.contains("_test_") ? "pk_test_" : "pk_live_";
                if (publishableKey == null || !publishableKey.startsWith(publishablePrefix)) {
                    throw new IllegalArgumentException("payment.stripe.publishable-key must be set and start with "
                            + publishablePrefix + ", in the same mode as payment.stripe.secret-key");
                }
                if (webhookSecret == null || !webhookSecret.startsWith("whsec_")) {
                    throw new IllegalArgumentException("payment.stripe.webhook-secret must start with whsec_");
                }
                requireSecret(webhookSecret, "payment.stripe.webhook-secret");
                if (webhookTolerance.isNegative() || webhookTolerance.isZero()
                        || webhookTolerance.compareTo(Duration.ofMinutes(15)) > 0) {
                    throw new IllegalArgumentException(
                            "payment.stripe.webhook-tolerance must be more than zero and at most 15 minutes");
                }
                requireTimeout(connectTimeout, "payment.stripe.connect-timeout");
                requireTimeout(readTimeout, "payment.stripe.read-timeout");
            }
        }

        /** True for test mode keys, where no real money moves. */
        public boolean testMode() {
            return secretKey != null && secretKey.contains("_test_");
        }

        /** The secret key and the webhook secret are left out, so that they never reach a log. */
        @Override
        public String toString() {
            return "Stripe[enabled=" + enabled + ", baseUrl=" + baseUrl + ", testMode=" + testMode()
                    + ", publishableKey=" + publishableKey + ", apiVersion=" + apiVersion
                    + ", webhookTolerance=" + webhookTolerance + "]";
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