package com.binaydungdung.quickcommerce.payment.gateways.stripe;

import com.binaydungdung.quickcommerce.payment.api.RefundId;
import com.binaydungdung.quickcommerce.payment.gateways.GatewayRefund;
import com.binaydungdung.quickcommerce.payment.gateways.GatewayUnavailableException;
import com.binaydungdung.quickcommerce.payment.gateways.RefundReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import static com.binaydungdung.quickcommerce.payment.TestPayments.rupees;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Refunds through Stripe's API, played by {@link FakeStripe}. */
class StripeRefundTest {

    private static final RefundReference REFERENCE =
            new RefundReference(new RefundId(UUID.fromString("1b2c3d4e-5f6a-4b7c-8d9e-0f1a2b3c4d5e")), 2);
    private static final String PENDING = """
            {"id": "re_3MtwBwLkdIwHu7ix0vZmRzLq", "object": "refund", "amount": 14950, "currency": "inr",
             "charge": "ch_3MtwBwLkdIwHu7ix28a3tqPb", "payment_intent": "pi_3MtwBwLkdIwHu7ix28a3tqPa",
             "status": "pending", "failure_reason": null,
             "metadata": {"refund_id": "1b2c3d4e-5f6a-4b7c-8d9e-0f1a2b3c4d5e", "refund_round": "2"}}""";

    private FakeStripe stripe;
    private StripePaymentGateway gateway;

    @BeforeEach
    void startStripe() throws IOException {
        stripe = new FakeStripe();
        gateway = StripePaymentGateway.create(RestClient.builder(), stripe.baseUrl(),
                "sk_test_4eC39HqLyjWDarjtT1zdp7dc", "2026-11-18.endive", Duration.ofSeconds(1),
                Duration.ofMillis(500));
    }

    @AfterEach
    void stopStripe() {
        stripe.close();
    }

    @Test
    void theWholeChargeIsRefundedWithOurReferenceAsMetadataAndItsIdempotencyKey() {
        stripe.answer(200, PENDING);

        GatewayRefund refund = gateway.refund("ch_3MtwBwLkdIwHu7ix28a3tqPb", rupees("149.50"), REFERENCE);

        assertThat(refund).isEqualTo(
                new GatewayRefund("re_3MtwBwLkdIwHu7ix0vZmRzLq", GatewayRefund.Status.PROCESSING, null));
        FakeStripe.Request request = stripe.lastRequest();
        assertThat(request.method()).isEqualTo("POST");
        assertThat(request.uri()).isEqualTo("/v1/refunds");
        assertThat(request.header("Idempotency-Key")).isEqualTo(REFERENCE.idempotencyKey());
        assertThat(request.header("Stripe-Version")).isEqualTo("2026-11-18.endive");
        assertThat(request.form()).containsExactlyInAnyOrderEntriesOf(Map.of(
                "charge", "ch_3MtwBwLkdIwHu7ix28a3tqPb",
                "amount", "14950",
                "metadata[refund_id]", "1b2c3d4e-5f6a-4b7c-8d9e-0f1a2b3c4d5e",
                "metadata[refund_round]", "2"));
    }

    @Test
    void aRefundIsReadByItsIdAndEveryStripeStatusBecomesOneOfOurs() {
        stripe.answer(200, PENDING.replace("\"pending\"", "\"succeeded\""));
        assertThat(gateway.findRefund("re_3MtwBwLkdIwHu7ix0vZmRzLq").status())
                .isEqualTo(GatewayRefund.Status.REFUNDED);
        assertThat(stripe.lastRequest().uri()).isEqualTo("/v1/refunds/re_3MtwBwLkdIwHu7ix0vZmRzLq");

        stripe.answer(200, PENDING.replace("\"pending\"", "\"requires_action\""));
        assertThat(gateway.findRefund("re_3MtwBwLkdIwHu7ix0vZmRzLq").status())
                .isEqualTo(GatewayRefund.Status.PROCESSING);

        stripe.answer(200, PENDING.replace("\"pending\"", "\"failed\"")
                .replace("\"failure_reason\": null", "\"failure_reason\": \"expired_or_canceled_card\""));
        assertThat(gateway.findRefund("re_3MtwBwLkdIwHu7ix0vZmRzLq")).isEqualTo(new GatewayRefund(
                "re_3MtwBwLkdIwHu7ix0vZmRzLq", GatewayRefund.Status.FAILED, "expired_or_canceled_card"));

        stripe.answer(200, PENDING.replace("\"pending\"", "\"canceled\""));
        assertThat(gateway.findRefund("re_3MtwBwLkdIwHu7ix0vZmRzLq"))
                .isEqualTo(new GatewayRefund("re_3MtwBwLkdIwHu7ix0vZmRzLq", GatewayRefund.Status.FAILED, "canceled"));
    }

    @Test
    void aRefundStripeSaysNoToIsRefusedWithItsMessage() {
        stripe.answer(400, """
                {"error": {"type": "invalid_request_error", "code": "charge_already_refunded",
                 "message": "Charge ch_3MtwBwLkdIwHu7ix28a3tqPb has already been refunded."}}""");

        assertThat(gateway.refund("ch_3MtwBwLkdIwHu7ix28a3tqPb", rupees("149.50"), REFERENCE)).isEqualTo(
                GatewayRefund.refused("Charge ch_3MtwBwLkdIwHu7ix28a3tqPb has already been refunded."));
    }

    @Test
    void aCallStillRunningWithTheSameKeyTooManyRequestsOrAServerErrorIsNoAnswer() {
        for (int status : new int[] {409, 429, 500}) {
            stripe.answer(status, "{\"error\": {\"type\": \"api_error\"}}");

            assertThatThrownBy(() -> gateway.refund("ch_3MtwBwLkdIwHu7ix28a3tqPb", rupees("149.50"), REFERENCE))
                    .isInstanceOf(GatewayUnavailableException.class)
                    .hasMessageContaining(String.valueOf(status));
        }
    }
}
