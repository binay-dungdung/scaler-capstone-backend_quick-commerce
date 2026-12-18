package com.binaydungdung.quickcommerce.payment.configs;

import com.binaydungdung.quickcommerce.payment.api.GatewayName;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.time.Duration;
import java.util.List;

import static com.binaydungdung.quickcommerce.payment.TestPayments.RAZORPAY_WEBHOOK_SECRET;
import static com.binaydungdung.quickcommerce.payment.TestPayments.STRIPE_WEBHOOK_SECRET;
import static com.binaydungdung.quickcommerce.payment.TestPayments.WEBHOOK_SECRET;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PaymentPropertiesTest {

    private static final PaymentProperties.Simulated SIMULATED =
            new PaymentProperties.Simulated(true, WEBHOOK_SECRET, null);
    private static final PaymentProperties.Razorpay RAZORPAY = razorpay("rzp_test_1DP5mmOlF5G5ag", "key-secret");
    private static final String PUBLISHABLE_KEY = "pk_test_TYooMQauvdEDq54NiTphI7jx";
    private static final PaymentProperties.Stripe STRIPE = stripe("sk_test_4eC39HqLyjWDarjtT1zdp7dc");

    @Test
    void createWhenUnsetShouldAllowTenMinutesAndCheckExpiryEveryThirtySeconds() {
        PaymentProperties properties = new PaymentProperties(null, null, GatewayName.SIMULATED, null, null,
                SIMULATED, null, null);

        assertThat(properties.payWithin()).isEqualTo(Duration.ofMinutes(10));
        assertThat(properties.expiry().interval()).isEqualTo(Duration.ofSeconds(30));
        assertThat(properties.expiry().batchSize()).isEqualTo(100);
        assertThat(properties.simulated().webhookTolerance()).isEqualTo(Duration.ofMinutes(5));
        assertThat(properties.razorpay().enabled()).isFalse();
        assertThat(properties.stripe().enabled()).isFalse();
        assertThat(properties.fallbackGateways()).isEmpty();
        assertThat(properties.gatewaysForNewPayments()).containsExactly(GatewayName.SIMULATED);
        assertThat(properties.circuitBreaker().failuresToOpen()).isEqualTo(5);
        assertThat(properties.circuitBreaker().openFor()).isEqualTo(Duration.ofSeconds(30));
    }

    @Test
    void gatewaysForNewPaymentsShouldReturnMainThenFallbacksInOrder() {
        PaymentProperties properties = new PaymentProperties(null, null, GatewayName.RAZORPAY,
                List.of(GatewayName.STRIPE, GatewayName.SIMULATED), null, SIMULATED, RAZORPAY, STRIPE);

        assertThat(properties.gatewaysForNewPayments())
                .containsExactly(GatewayName.RAZORPAY, GatewayName.STRIPE, GatewayName.SIMULATED);
        assertThat(properties.isTurnedOn(GatewayName.STRIPE)).isTrue();
    }

    @Test
    void createWhenFallbackIsOffOrRepeatedShouldThrowException() {
        assertThatThrownBy(() -> new PaymentProperties(null, null, GatewayName.RAZORPAY,
                List.of(GatewayName.STRIPE), null, SIMULATED, RAZORPAY, null))
                .hasMessageContaining("payment.fallback-gateways names STRIPE, which is not turned on");
        assertThatThrownBy(() -> new PaymentProperties(null, null, GatewayName.RAZORPAY,
                List.of(GatewayName.RAZORPAY), null, SIMULATED, RAZORPAY, STRIPE))
                .hasMessageContaining("payment.fallback-gateways names RAZORPAY, which is already");
        assertThatThrownBy(() -> new PaymentProperties(null, null, GatewayName.RAZORPAY,
                List.of(GatewayName.STRIPE, GatewayName.STRIPE), null, SIMULATED, RAZORPAY, STRIPE))
                .hasMessageContaining("payment.fallback-gateways names STRIPE, which is already");
    }

    @Test
    void createWhenSimulatedFallbackWithLiveKeysShouldThrowException() {
        PaymentProperties.Razorpay liveRazorpay = razorpay("rzp_live_1DP5mmOlF5G5ag", "key-secret");
        PaymentProperties.Stripe liveStripe = stripe("rk_live_51H8xyz");

        assertThatThrownBy(() -> new PaymentProperties(null, null, GatewayName.RAZORPAY,
                List.of(GatewayName.SIMULATED), null, SIMULATED, liveRazorpay, null))
                .hasMessageContaining("cannot name SIMULATED while a gateway uses live keys");
        assertThatThrownBy(() -> new PaymentProperties(null, null, GatewayName.RAZORPAY,
                List.of(GatewayName.SIMULATED), null, SIMULATED, RAZORPAY, liveStripe))
                .hasMessageContaining("cannot name SIMULATED while a gateway uses live keys");
        assertThat(new PaymentProperties(null, null, GatewayName.RAZORPAY, List.of(GatewayName.STRIPE), null,
                null, liveRazorpay, liveStripe).fallbackGateways()).containsExactly(GatewayName.STRIPE);
    }

    @Test
    void createWhenUnsetShouldUseRazorpayAddressAndTimeouts() {
        PaymentProperties properties = new PaymentProperties(null, null, GatewayName.RAZORPAY, null, null, null,
                RAZORPAY, null);

        assertThat(properties.razorpay().baseUrl()).isEqualTo(URI.create("https://api.razorpay.com"));
        assertThat(properties.razorpay().connectTimeout()).isEqualTo(Duration.ofSeconds(2));
        assertThat(properties.razorpay().readTimeout()).isEqualTo(Duration.ofSeconds(10));
        assertThat(properties.simulated().enabled()).isFalse();
    }

    @Test
    void createWhenUnsetShouldUseStripeAddressVersionTimeoutsAndTolerance() {
        PaymentProperties properties = new PaymentProperties(null, null, GatewayName.STRIPE, null, null, null, null,
                STRIPE);

        assertThat(properties.stripe().baseUrl()).isEqualTo(URI.create("https://api.stripe.com"));
        assertThat(properties.stripe().apiVersion()).isEqualTo(PaymentProperties.Stripe.API_VERSION);
        assertThat(properties.stripe().webhookTolerance()).isEqualTo(Duration.ofMinutes(5));
        assertThat(properties.stripe().connectTimeout()).isEqualTo(Duration.ofSeconds(2));
        assertThat(properties.stripe().readTimeout()).isEqualTo(Duration.ofSeconds(10));
        assertThat(properties.stripe().testMode()).isTrue();
        assertThat(stripe("rk_live_51H8xyz").testMode()).isFalse();
    }

    @Test
    void createWhenNewPaymentsGatewayIsMissingOrOffShouldThrowException() {
        assertThatThrownBy(() -> new PaymentProperties(null, null, null, null, null, SIMULATED, RAZORPAY,
                STRIPE))
                .hasMessageContaining("payment.new-payments-gateway must be set");
        assertThatThrownBy(() -> new PaymentProperties(null, null, GatewayName.RAZORPAY, null, null, SIMULATED,
                null, STRIPE))
                .hasMessageContaining("RAZORPAY, which is not turned on");
        assertThatThrownBy(() -> new PaymentProperties(null, null, GatewayName.SIMULATED, null, null, null,
                RAZORPAY, STRIPE))
                .hasMessageContaining("SIMULATED, which is not turned on");
        assertThatThrownBy(() -> new PaymentProperties(null, null, GatewayName.STRIPE, null, null, SIMULATED,
                RAZORPAY, null))
                .hasMessageContaining("STRIPE, which is not turned on");
    }

    @Test
    void createWhenGatewayIsOffShouldNeedNoSecrets() {
        PaymentProperties.Simulated simulatedOff = new PaymentProperties.Simulated(false, null, null);
        PaymentProperties.Razorpay razorpayOff = new PaymentProperties.Razorpay(false, null, null, null, null, null,
                null);
        PaymentProperties.Stripe stripeOff = new PaymentProperties.Stripe(false, null, null, null, null, null, null,
                null, null);

        assertThat(simulatedOff.enabled()).isFalse();
        assertThat(razorpayOff.enabled()).isFalse();
        assertThat(stripeOff.enabled()).isFalse();
    }

    @Test
    void createWhenGatewayIsOnWithoutSecretShouldThrowException() {
        assertThatThrownBy(() -> new PaymentProperties.Simulated(true, null, null))
                .hasMessageContaining("payment.simulated.webhook-secret");
        assertThatThrownBy(() -> new PaymentProperties.Simulated(true, "too-short", null))
                .hasMessageContaining("payment.simulated.webhook-secret");
        assertThatThrownBy(() -> razorpay(null, "key-secret"))
                .hasMessageContaining("payment.razorpay.key-id");
        assertThatThrownBy(() -> razorpay("1DP5mmOlF5G5ag", "key-secret"))
                .hasMessageContaining("payment.razorpay.key-id");
        assertThatThrownBy(() -> razorpay("rzp_test_1DP5mmOlF5G5ag", " "))
                .hasMessageContaining("payment.razorpay.key-secret");
        assertThatThrownBy(() -> new PaymentProperties.Razorpay(true, null, "rzp_test_1DP5mmOlF5G5ag", "key-secret",
                "too-short", null, null))
                .hasMessageContaining("payment.razorpay.webhook-secret");
        assertThatThrownBy(() -> stripe(null))
                .hasMessageContaining("payment.stripe.secret-key");
        assertThatThrownBy(() -> stripe("pk_test_4eC39HqLyjWDarjtT1zdp7dc"))
                .hasMessageContaining("payment.stripe.secret-key");
        assertThatThrownBy(() -> new PaymentProperties.Stripe(true, null, "sk_test_4eC39HqLyjWDarjtT1zdp7dc",
                PUBLISHABLE_KEY, null, null, null, null, null))
                .hasMessageContaining("payment.stripe.webhook-secret");
        assertThatThrownBy(() -> new PaymentProperties.Stripe(true, null, "sk_test_4eC39HqLyjWDarjtT1zdp7dc",
                PUBLISHABLE_KEY, "test-stripe-webhook-secret-without-its-prefix", null, null, null, null))
                .hasMessageContaining("payment.stripe.webhook-secret must start with whsec_");
        assertThatThrownBy(() -> new PaymentProperties.Stripe(true, null, "sk_test_4eC39HqLyjWDarjtT1zdp7dc",
                PUBLISHABLE_KEY, "whsec_short", null, null, null, null))
                .hasMessageContaining("payment.stripe.webhook-secret must have at least 32 characters");
    }

    @Test
    void createWhenStripeKeyIsFromCliSandboxShouldBeTestMode() {
        PaymentProperties.Stripe stripe = stripe("rkcs_test_51H8xyzSandboxKey", PUBLISHABLE_KEY);

        assertThat(stripe.testMode()).isTrue();
        assertThatThrownBy(() -> stripe("rkcs_test_51H8xyzSandboxKey", "pk_live_51H8xyz"))
                .hasMessageContaining("payment.stripe.publishable-key must be set and start with pk_test_");
        assertThatThrownBy(() -> stripe("rkcs_live_51H8xyz", "pk_live_51H8xyz"))
                .hasMessageContaining("payment.stripe.secret-key must be set and start with");
    }

    @Test
    void createWhenStripeKeysAreInDifferentModesShouldThrowException() {
        assertThatThrownBy(() -> stripe("sk_test_4eC39HqLyjWDarjtT1zdp7dc", null))
                .hasMessageContaining("payment.stripe.publishable-key must be set and start with pk_test_");
        assertThatThrownBy(() -> stripe("sk_test_4eC39HqLyjWDarjtT1zdp7dc", "pk_live_51H8xyz"))
                .hasMessageContaining("payment.stripe.publishable-key must be set and start with pk_test_");
        assertThatThrownBy(() -> stripe("rk_live_51H8xyz", PUBLISHABLE_KEY))
                .hasMessageContaining("payment.stripe.publishable-key must be set and start with pk_live_");
        assertThatThrownBy(() -> stripe("sk_test_4eC39HqLyjWDarjtT1zdp7dc", "sk_test_4eC39HqLyjWDarjtT1zdp7dc"))
                .hasMessageContaining("payment.stripe.publishable-key");
    }

    @Test
    void publicKeyShouldReturnRazorpayKeyIdOrStripePublishableKeyAndNoneForSimulated() {
        PaymentProperties properties = new PaymentProperties(null, null, GatewayName.RAZORPAY, null, null, SIMULATED,
                RAZORPAY, STRIPE);
        PaymentProperties onlySimulated = new PaymentProperties(null, null, GatewayName.SIMULATED, null, null,
                SIMULATED, null, null);

        assertThat(properties.publicKey(GatewayName.RAZORPAY)).isEqualTo("rzp_test_1DP5mmOlF5G5ag");
        assertThat(properties.publicKey(GatewayName.STRIPE)).isEqualTo(PUBLISHABLE_KEY);
        assertThat(properties.publicKey(GatewayName.SIMULATED)).isNull();
        assertThat(onlySimulated.publicKey(GatewayName.RAZORPAY)).isNull();
        assertThat(onlySimulated.publicKey(GatewayName.STRIPE)).isNull();
    }

    @Test
    void toStringShouldHideSecrets() {
        assertThat(RAZORPAY.toString()).contains("rzp_test_1DP5mmOlF5G5ag")
                .doesNotContain("key-secret", RAZORPAY_WEBHOOK_SECRET);
        assertThat(SIMULATED.toString()).doesNotContain(WEBHOOK_SECRET);
        assertThat(STRIPE.toString()).contains("testMode=true", PUBLISHABLE_KEY)
                .doesNotContain("sk_test_4eC39HqLyjWDarjtT1zdp7dc", STRIPE_WEBHOOK_SECRET);
    }

    @Test
    void createWhenValuesAreInvalidShouldThrowException() {
        assertThatThrownBy(() -> new PaymentProperties(Duration.ofSeconds(30), null, GatewayName.SIMULATED, null, null,
                SIMULATED, null, null))
                .hasMessageContaining("payment.pay-within");
        assertThatThrownBy(() -> new PaymentProperties(Duration.ofMinutes(61), null, GatewayName.SIMULATED, null, null,
                SIMULATED, null, null))
                .hasMessageContaining("payment.pay-within");
        assertThatThrownBy(() -> new PaymentProperties.CircuitBreaker(0, null))
                .hasMessageContaining("payment.circuit-breaker.failures-to-open");
        assertThatThrownBy(() -> new PaymentProperties.CircuitBreaker(101, null))
                .hasMessageContaining("payment.circuit-breaker.failures-to-open");
        assertThatThrownBy(() -> new PaymentProperties.CircuitBreaker(null, Duration.ofMillis(500)))
                .hasMessageContaining("payment.circuit-breaker.open-for");
        assertThatThrownBy(() -> new PaymentProperties.CircuitBreaker(null, Duration.ofMinutes(11)))
                .hasMessageContaining("payment.circuit-breaker.open-for");
        assertThatThrownBy(() -> new PaymentProperties.Expiry(Duration.ZERO, null))
                .hasMessageContaining("payment.expiry.interval");
        assertThatThrownBy(() -> new PaymentProperties.Expiry(null, 0))
                .hasMessageContaining("payment.expiry.batch-size");
        assertThatThrownBy(() -> new PaymentProperties.Simulated(true, WEBHOOK_SECRET, Duration.ofMinutes(16)))
                .hasMessageContaining("payment.simulated.webhook-tolerance");
        assertThatThrownBy(() -> new PaymentProperties.Razorpay(true, null, "rzp_test_1DP5mmOlF5G5ag", "key-secret",
                RAZORPAY_WEBHOOK_SECRET, Duration.ZERO, null))
                .hasMessageContaining("payment.razorpay.connect-timeout");
        assertThatThrownBy(() -> new PaymentProperties.Razorpay(true, null, "rzp_test_1DP5mmOlF5G5ag", "key-secret",
                RAZORPAY_WEBHOOK_SECRET, null, Duration.ofSeconds(31)))
                .hasMessageContaining("payment.razorpay.read-timeout");
        assertThatThrownBy(() -> new PaymentProperties.Stripe(true, null, "sk_test_4eC39HqLyjWDarjtT1zdp7dc",
                PUBLISHABLE_KEY, STRIPE_WEBHOOK_SECRET, null, Duration.ofMinutes(16), null, null))
                .hasMessageContaining("payment.stripe.webhook-tolerance");
        assertThatThrownBy(() -> new PaymentProperties.Stripe(true, null, "sk_test_4eC39HqLyjWDarjtT1zdp7dc",
                PUBLISHABLE_KEY, STRIPE_WEBHOOK_SECRET, null, null, Duration.ZERO, null))
                .hasMessageContaining("payment.stripe.connect-timeout");
        assertThatThrownBy(() -> new PaymentProperties.Stripe(true, null, "sk_test_4eC39HqLyjWDarjtT1zdp7dc",
                PUBLISHABLE_KEY, STRIPE_WEBHOOK_SECRET, null, null, null, Duration.ofSeconds(31)))
                .hasMessageContaining("payment.stripe.read-timeout");
    }

    private static PaymentProperties.Razorpay razorpay(String keyId, String keySecret) {
        return new PaymentProperties.Razorpay(true, null, keyId, keySecret, RAZORPAY_WEBHOOK_SECRET, null, null);
    }

    /** With a publishable key in the secret key's mode. */
    private static PaymentProperties.Stripe stripe(String secretKey) {
        String publishableKey = secretKey != null && secretKey.contains("_live_") ? "pk_live_51H8xyz" : PUBLISHABLE_KEY;
        return stripe(secretKey, publishableKey);
    }

    private static PaymentProperties.Stripe stripe(String secretKey, String publishableKey) {
        return new PaymentProperties.Stripe(true, null, secretKey, publishableKey, STRIPE_WEBHOOK_SECRET, null, null,
                null, null);
    }
}
