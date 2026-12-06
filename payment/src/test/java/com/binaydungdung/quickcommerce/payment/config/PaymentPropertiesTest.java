package com.binaydungdung.quickcommerce.payment.config;

import com.binaydungdung.quickcommerce.payment.api.GatewayName;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.time.Duration;

import static com.binaydungdung.quickcommerce.payment.TestPayments.RAZORPAY_WEBHOOK_SECRET;
import static com.binaydungdung.quickcommerce.payment.TestPayments.WEBHOOK_SECRET;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PaymentPropertiesTest {

    private static final PaymentProperties.Simulated SIMULATED =
            new PaymentProperties.Simulated(true, WEBHOOK_SECRET, null);
    private static final PaymentProperties.Razorpay RAZORPAY = razorpay("rzp_test_1DP5mmOlF5G5ag", "key-secret");

    @Test
    void aPaymentCanBePaidForTenMinutesAndRunOutOnesAreLookedAtEveryThirtySeconds() {
        PaymentProperties properties = new PaymentProperties(null, null, GatewayName.SIMULATED, SIMULATED, null);

        assertThat(properties.payWithin()).isEqualTo(Duration.ofMinutes(10));
        assertThat(properties.expiry().interval()).isEqualTo(Duration.ofSeconds(30));
        assertThat(properties.expiry().batchSize()).isEqualTo(100);
        assertThat(properties.simulated().webhookTolerance()).isEqualTo(Duration.ofMinutes(5));
        assertThat(properties.razorpay().enabled()).isFalse();
    }

    @Test
    void razorpayIsCalledAtItsOwnAddressAndGivenUpOnAfterTwoSecondsToConnectAndTenToAnswer() {
        PaymentProperties properties = new PaymentProperties(null, null, GatewayName.RAZORPAY, null, RAZORPAY);

        assertThat(properties.razorpay().baseUrl()).isEqualTo(URI.create("https://api.razorpay.com"));
        assertThat(properties.razorpay().connectTimeout()).isEqualTo(Duration.ofSeconds(2));
        assertThat(properties.razorpay().readTimeout()).isEqualTo(Duration.ofSeconds(10));
        assertThat(properties.simulated().enabled()).isFalse();
    }

    @Test
    void theGatewayForNewPaymentsMustBeNamedAndTurnedOn() {
        assertThatThrownBy(() -> new PaymentProperties(null, null, null, SIMULATED, RAZORPAY))
                .hasMessageContaining("payment.new-payments-gateway must be set");
        assertThatThrownBy(() -> new PaymentProperties(null, null, GatewayName.RAZORPAY, SIMULATED, null))
                .hasMessageContaining("RAZORPAY, which is not turned on");
        assertThatThrownBy(() -> new PaymentProperties(null, null, GatewayName.SIMULATED, null, RAZORPAY))
                .hasMessageContaining("SIMULATED, which is not turned on");
    }

    @Test
    void aGatewayThatIsTurnedOffNeedsNoSecrets() {
        PaymentProperties.Simulated simulatedOff = new PaymentProperties.Simulated(false, null, null);
        PaymentProperties.Razorpay razorpayOff = new PaymentProperties.Razorpay(false, null, null, null, null, null,
                null);

        assertThat(simulatedOff.enabled()).isFalse();
        assertThat(razorpayOff.enabled()).isFalse();
    }

    @Test
    void theAppDoesNotStartWhenATurnedOnGatewayMissesASecret() {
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
    }

    @Test
    void secretsNeverShowInTheTextOfTheProperties() {
        assertThat(RAZORPAY.toString()).contains("rzp_test_1DP5mmOlF5G5ag")
                .doesNotContain("key-secret", RAZORPAY_WEBHOOK_SECRET);
        assertThat(SIMULATED.toString()).doesNotContain(WEBHOOK_SECRET);
    }

    @Test
    void nonsenseValuesStopTheAppFromStarting() {
        assertThatThrownBy(() -> new PaymentProperties(Duration.ofSeconds(30), null, GatewayName.SIMULATED,
                SIMULATED, null))
                .hasMessageContaining("payment.pay-within");
        assertThatThrownBy(() -> new PaymentProperties(Duration.ofMinutes(61), null, GatewayName.SIMULATED,
                SIMULATED, null))
                .hasMessageContaining("payment.pay-within");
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
    }

    private static PaymentProperties.Razorpay razorpay(String keyId, String keySecret) {
        return new PaymentProperties.Razorpay(true, null, keyId, keySecret, RAZORPAY_WEBHOOK_SECRET, null, null);
    }
}