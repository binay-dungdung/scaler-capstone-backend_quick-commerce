package com.binaydungdung.quickcommerce.payment.config;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static com.binaydungdung.quickcommerce.payment.TestPayments.WEBHOOK_SECRET;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PaymentPropertiesTest {

    private static final PaymentProperties.Gateway GATEWAY = new PaymentProperties.Gateway(WEBHOOK_SECRET, null);

    @Test
    void aPaymentCanBePaidForTenMinutesAndRunOutOnesAreLookedAtEveryThirtySeconds() {
        PaymentProperties properties = new PaymentProperties(null, null, GATEWAY);

        assertThat(properties.payWithin()).isEqualTo(Duration.ofMinutes(10));
        assertThat(properties.expiry().interval()).isEqualTo(Duration.ofSeconds(30));
        assertThat(properties.expiry().batchSize()).isEqualTo(100);
        assertThat(properties.gateway().webhookTolerance()).isEqualTo(Duration.ofMinutes(5));
    }

    @Test
    void theAppDoesNotStartWithoutAWebhookSecretThatIsHardToGuess() {
        assertThatThrownBy(() -> new PaymentProperties(null, null, null))
                .hasMessageContaining("payment.gateway.webhook-secret");
        assertThatThrownBy(() -> new PaymentProperties.Gateway("too-short", null))
                .hasMessageContaining("payment.gateway.webhook-secret");
    }

    @Test
    void nonsenseValuesStopTheAppFromStarting() {
        assertThatThrownBy(() -> new PaymentProperties(Duration.ofSeconds(30), null, GATEWAY))
                .hasMessageContaining("payment.pay-within");
        assertThatThrownBy(() -> new PaymentProperties(Duration.ofMinutes(61), null, GATEWAY))
                .hasMessageContaining("payment.pay-within");
        assertThatThrownBy(() -> new PaymentProperties.Expiry(Duration.ZERO, null))
                .hasMessageContaining("payment.expiry.interval");
        assertThatThrownBy(() -> new PaymentProperties.Expiry(null, 0))
                .hasMessageContaining("payment.expiry.batch-size");
        assertThatThrownBy(() -> new PaymentProperties.Gateway(WEBHOOK_SECRET, Duration.ofMinutes(16)))
                .hasMessageContaining("payment.gateway.webhook-tolerance");
    }
}