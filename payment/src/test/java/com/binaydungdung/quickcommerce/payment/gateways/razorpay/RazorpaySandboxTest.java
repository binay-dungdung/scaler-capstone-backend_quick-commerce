package com.binaydungdung.quickcommerce.payment.gateways.razorpay;

import com.binaydungdung.quickcommerce.payment.api.PaymentId;
import com.binaydungdung.quickcommerce.payment.gateways.GatewayOrder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.UUID;

import static com.binaydungdung.quickcommerce.payment.TestPayments.rupees;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Calls Razorpay's real API in test mode, where no money moves. It runs only where RAZORPAY_KEY_ID and
 * RAZORPAY_KEY_SECRET hold test mode keys (rzp_test_...), such as on a developer's laptop, and is skipped everywhere
 * else. It catches what a fake cannot: a field Razorpay renamed, or keys that no longer work.
 */
@EnabledIfEnvironmentVariable(named = "RAZORPAY_KEY_ID", matches = "rzp_test_.+")
@EnabledIfEnvironmentVariable(named = "RAZORPAY_KEY_SECRET", matches = ".+")
class RazorpaySandboxTest {

    private final RazorpayPaymentGateway gateway = RazorpayPaymentGateway.create(RestClient.builder(),
            "https://api.razorpay.com", System.getenv("RAZORPAY_KEY_ID"), System.getenv("RAZORPAY_KEY_SECRET"),
            Duration.ofSeconds(5), Duration.ofSeconds(15));

    @Test
    void anOrderOpenedInTestModeIsFoundByItsReceiptAndHasNoCapturedPaymentYet() {
        PaymentId paymentId = new PaymentId(UUID.randomUUID());

        GatewayOrder order = gateway.createOrder(paymentId, rupees("1.00"));

        assertThat(order.id()).startsWith("order_");
        assertThat(gateway.findOrder(paymentId)).contains(order);
        assertThat(gateway.findCapturedPayment(order.id())).isEmpty();
    }
}