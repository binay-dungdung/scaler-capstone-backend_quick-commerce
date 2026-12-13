package com.binaydungdung.quickcommerce.payment.gateways.stripe;

import com.binaydungdung.quickcommerce.payment.api.PaymentId;
import com.binaydungdung.quickcommerce.payment.configs.PaymentProperties;
import com.binaydungdung.quickcommerce.payment.gateways.GatewayOrder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.UUID;

import static com.binaydungdung.quickcommerce.payment.TestPayments.rupees;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Calls Stripe's real API in test mode, where no money moves. It runs only where STRIPE_SECRET_KEY holds a test mode
 * key (sk_test_ or rk_test_), such as on a developer's laptop, and is skipped everywhere else. It catches what a fake
 * cannot: a field Stripe renamed in the API version we ask for, or a key that no longer works.
 */
@EnabledIfEnvironmentVariable(named = "STRIPE_SECRET_KEY", matches = "(sk|rk)_test_.+")
class StripeSandboxTest {

    private final StripePaymentGateway gateway = StripePaymentGateway.create(RestClient.builder(),
            "https://api.stripe.com", System.getenv("STRIPE_SECRET_KEY"), PaymentProperties.Stripe.API_VERSION,
            Duration.ofSeconds(5), Duration.ofSeconds(15));

    @Test
    void aPaymentIntentCreatedTwiceForOnePaymentIsTheSameOneAndIsNotPaidYet() {
        PaymentId paymentId = new PaymentId(UUID.randomUUID());

        GatewayOrder order = gateway.createOrder(paymentId, rupees("50.00"));
        GatewayOrder again = gateway.createOrder(paymentId, rupees("50.00"));

        assertThat(order.id()).startsWith("pi_");
        assertThat(again).isEqualTo(order);
        assertThat(gateway.findCapturedPayment(order.id())).isEmpty();
    }
}
