package com.binaydungdung.quickcommerce.payment.gateways.razorpay;

import com.binaydungdung.quickcommerce.payment.api.RefundId;
import com.binaydungdung.quickcommerce.payment.gateways.GatewayRefund;
import com.binaydungdung.quickcommerce.payment.gateways.GatewayUnavailableException;
import com.binaydungdung.quickcommerce.payment.gateways.RefundReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.time.Duration;
import java.util.UUID;

import static com.binaydungdung.quickcommerce.payment.TestPayments.rupees;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Refunds through Razorpay's API, played by {@link FakeRazorpay}. */
class RazorpayRefundTest {

    private static final RefundReference REFERENCE =
            new RefundReference(new RefundId(UUID.fromString("1b2c3d4e-5f6a-4b7c-8d9e-0f1a2b3c4d5e")), 1);
    private static final String PENDING = """
            {"id": "rfnd_FP8QHiV938haTz", "entity": "refund", "amount": 14950, "currency": "INR",
             "payment_id": "pay_29QQoUBi66xm2f", "notes": {"refund_id": "1b2c3d4e-5f6a-4b7c-8d9e-0f1a2b3c4d5e",
             "refund_round": "1"}, "receipt": null, "status": "pending", "speed_requested": "normal",
             "speed_processed": "normal", "created_at": 1765000000}""";

    private final ObjectMapper objectMapper = new ObjectMapper();
    private FakeRazorpay razorpay;
    private RazorpayPaymentGateway gateway;

    @BeforeEach
    void startRazorpay() throws IOException {
        razorpay = new FakeRazorpay();
        gateway = RazorpayPaymentGateway.create(RestClient.builder(), razorpay.baseUrl(), "rzp_test_1DP5mmOlF5G5ag",
                "thisisatestsecret", Duration.ofSeconds(1), Duration.ofMillis(500));
    }

    @AfterEach
    void stopRazorpay() {
        razorpay.close();
    }

    @Test
    void refundShouldSendWholeAmountWithReferenceAndIdempotencyKey() throws Exception {
        razorpay.answer(200, PENDING);

        GatewayRefund refund = gateway.refund("pay_29QQoUBi66xm2f", rupees("149.50"), REFERENCE);

        assertThat(refund).isEqualTo(new GatewayRefund("rfnd_FP8QHiV938haTz", GatewayRefund.Status.PROCESSING, null));
        FakeRazorpay.Request request = razorpay.lastRequest();
        assertThat(request.method()).isEqualTo("POST");
        assertThat(request.uri()).isEqualTo("/v1/payments/pay_29QQoUBi66xm2f/refund");
        assertThat(request.refundIdempotencyKey()).isEqualTo(REFERENCE.idempotencyKey());
        JsonNode sent = objectMapper.readTree(request.body());
        assertThat(sent.path("amount").asLong()).isEqualTo(14950);
        assertThat(sent.path("speed").asText()).isEqualTo("normal");
        assertThat(sent.at("/notes/refund_id").asText()).isEqualTo(REFERENCE.refundId().value().toString());
        assertThat(sent.at("/notes/refund_round").asText()).isEqualTo("1");
    }

    @Test
    void findRefundShouldMapStatusToOurs() {
        razorpay.answer(200, PENDING.replace("\"pending\"", "\"processed\""));
        assertThat(gateway.findRefund("rfnd_FP8QHiV938haTz"))
                .isEqualTo(new GatewayRefund("rfnd_FP8QHiV938haTz", GatewayRefund.Status.REFUNDED, null));
        assertThat(razorpay.lastRequest().method()).isEqualTo("GET");
        assertThat(razorpay.lastRequest().uri()).isEqualTo("/v1/refunds/rfnd_FP8QHiV938haTz");

        razorpay.answer(200, PENDING.replace("\"pending\"", "\"failed\""));
        assertThat(gateway.findRefund("rfnd_FP8QHiV938haTz").status()).isEqualTo(GatewayRefund.Status.FAILED);
    }

    @Test
    void refundWhenRazorpayRefusesShouldReturnRefusedWithReason() {
        razorpay.answer(400, """
                {"error": {"code": "BAD_REQUEST_ERROR",
                 "description": "Your account does not have enough balance to carry out the refund operation."}}""");

        assertThat(gateway.refund("pay_29QQoUBi66xm2f", rupees("149.50"), REFERENCE)).isEqualTo(GatewayRefund.refused(
                "Your account does not have enough balance to carry out the refund operation."));
    }

    @Test
    void refundWhenKeyInUseOrServerErrorShouldThrowGatewayUnavailable() {
        razorpay.answer(409, """
                {"error": {"code": "BAD_REQUEST_ERROR",
                 "description": "Another request with the same idempotency key is still in progress"}}""");
        assertThatThrownBy(() -> gateway.refund("pay_29QQoUBi66xm2f", rupees("149.50"), REFERENCE))
                .isInstanceOf(GatewayUnavailableException.class)
                .hasMessageContaining("409");

        razorpay.answer(502, "{}");
        assertThatThrownBy(() -> gateway.refund("pay_29QQoUBi66xm2f", rupees("149.50"), REFERENCE))
                .isInstanceOf(GatewayUnavailableException.class);
        assertThatThrownBy(() -> gateway.findRefund("rfnd_FP8QHiV938haTz"))
                .isInstanceOf(GatewayUnavailableException.class);
    }

    @Test
    void refundWhenAnswerHasNoRefundIdShouldThrowGatewayUnavailable() {
        razorpay.answer(200, "{}");

        assertThatThrownBy(() -> gateway.refund("pay_29QQoUBi66xm2f", rupees("149.50"), REFERENCE))
                .isInstanceOf(GatewayUnavailableException.class);
    }
}
