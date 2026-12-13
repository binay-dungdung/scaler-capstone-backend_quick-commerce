package com.binaydungdung.quickcommerce.payment.gateways.razorpay;

import com.binaydungdung.quickcommerce.payment.api.GatewayName;
import com.binaydungdung.quickcommerce.payment.api.PaymentId;
import com.binaydungdung.quickcommerce.payment.gateways.CapturedPayment;
import com.binaydungdung.quickcommerce.payment.gateways.GatewayOrder;
import com.binaydungdung.quickcommerce.payment.gateways.GatewayUnavailableException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.UUID;

import static com.binaydungdung.quickcommerce.payment.TestPayments.rupees;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RazorpayPaymentGatewayTest {

    private static final String KEY_ID = "rzp_test_1DP5mmOlF5G5ag";
    private static final String KEY_SECRET = "thisisatestsecret";
    private static final PaymentId PAYMENT_ID = new PaymentId(UUID.fromString("5e4d3c2b-1a09-4f8e-9d7c-6b5a4f3e2d1c"));

    private final ObjectMapper objectMapper = new ObjectMapper();
    private FakeRazorpay razorpay;
    private RazorpayPaymentGateway gateway;

    @BeforeEach
    void startRazorpay() throws IOException {
        razorpay = new FakeRazorpay();
        gateway = gatewayAt(razorpay.baseUrl());
    }

    @AfterEach
    void stopRazorpay() {
        razorpay.close();
    }

    @Test
    void anOrderIsOpenedForTheAmountInPaiseWithOurPaymentIdAsItsReceipt() throws Exception {
        razorpay.answer(200, """
                {"id": "order_IluGWxBm9U8zJ8", "entity": "order", "amount": 14950, "amount_paid": 0,
                 "amount_due": 14950, "currency": "INR", "receipt": "5e4d3c2b-1a09-4f8e-9d7c-6b5a4f3e2d1c",
                 "offer_id": null, "status": "created", "attempts": 0, "notes": [], "created_at": 1765000000}""");

        GatewayOrder order = gateway.createOrder(PAYMENT_ID, rupees("149.50"));

        assertThat(gateway.name()).isEqualTo(GatewayName.RAZORPAY);
        assertThat(order).isEqualTo(new GatewayOrder("order_IluGWxBm9U8zJ8"));
        FakeRazorpay.Request request = razorpay.lastRequest();
        assertThat(request.method()).isEqualTo("POST");
        assertThat(request.uri()).isEqualTo("/v1/orders");
        assertThat(request.authorization()).isEqualTo("Basic " + Base64.getEncoder()
                .encodeToString((KEY_ID + ":" + KEY_SECRET).getBytes(StandardCharsets.UTF_8)));
        JsonNode sent = objectMapper.readTree(request.body());
        assertThat(sent.path("amount").asLong()).isEqualTo(14950);
        assertThat(sent.path("currency").asText()).isEqualTo("INR");
        assertThat(sent.path("receipt").asText()).isEqualTo(PAYMENT_ID.value().toString());
        assertThat(sent.at("/notes/payment_id").asText()).isEqualTo(PAYMENT_ID.value().toString());
    }

    @Test
    void anOrderOpenedEarlierIsFoundByItsReceipt() {
        razorpay.answer(200, """
                {"entity": "collection", "count": 1, "items": [
                  {"id": "order_IluGWxBm9U8zJ8", "entity": "order", "amount": 14950, "currency": "INR",
                   "receipt": "5e4d3c2b-1a09-4f8e-9d7c-6b5a4f3e2d1c", "status": "created"}]}""");

        assertThat(gateway.findOrder(PAYMENT_ID)).contains(new GatewayOrder("order_IluGWxBm9U8zJ8"));
        assertThat(razorpay.lastRequest().method()).isEqualTo("GET");
        assertThat(razorpay.lastRequest().uri()).isEqualTo("/v1/orders?receipt=" + PAYMENT_ID.value());

        razorpay.answer(200, """
                {"entity": "collection", "count": 0, "items": []}""");
        assertThat(gateway.findOrder(PAYMENT_ID)).isEmpty();
    }

    @Test
    void razorpayHasNoCallToCloseAnOrderSoClosingOneSendsNothing() {
        gateway.closeOrder("order_IluGWxBm9U8zJ8");

        assertThat(razorpay.requests()).isEmpty();
    }

    @Test
    void theCapturedPaymentOfAnOrderIsFoundAmongItsFailedAttempts() {
        razorpay.answer(200, """
                {"entity": "collection", "count": 2, "items": [
                  {"id": "pay_29QQoUBi66xm2f", "entity": "payment", "amount": 14950, "currency": "INR",
                   "status": "failed", "captured": false, "order_id": "order_IluGWxBm9U8zJ8", "method": "upi",
                   "error_code": "BAD_REQUEST_ERROR", "error_description": "Payment was declined by the bank",
                   "error_reason": "payment_declined"},
                  {"id": "pay_29QQoUBi66xm2g", "entity": "payment", "amount": 14950, "currency": "INR",
                   "status": "captured", "captured": true, "order_id": "order_IluGWxBm9U8zJ8", "method": "upi",
                   "error_code": null, "error_description": null}]}""");

        assertThat(gateway.findCapturedPayment("order_IluGWxBm9U8zJ8"))
                .contains(new CapturedPayment("pay_29QQoUBi66xm2g", rupees("149.50")));
        assertThat(razorpay.lastRequest().uri()).isEqualTo("/v1/orders/order_IluGWxBm9U8zJ8/payments");
    }

    @Test
    void anOrderWithOnlyFailedOrAuthorizedAttemptsHasNoCapturedPayment() {
        razorpay.answer(200, """
                {"entity": "collection", "count": 2, "items": [
                  {"id": "pay_1", "amount": 14950, "currency": "INR", "status": "failed", "captured": false,
                   "order_id": "order_1"},
                  {"id": "pay_2", "amount": 14950, "currency": "INR", "status": "authorized", "captured": false,
                   "order_id": "order_1"}]}""");

        assertThat(gateway.findCapturedPayment("order_1")).isEmpty();
    }

    @Test
    void aServerErrorWrongKeysOrAnAnswerWithoutAnIdMeanTheGatewayIsUnavailable() {
        razorpay.answer(502, "<html>Bad Gateway</html>");
        assertThatThrownBy(() -> gateway.createOrder(PAYMENT_ID, rupees("10")))
                .isInstanceOf(GatewayUnavailableException.class)
                .hasMessageContaining("HTTP 502");

        razorpay.answer(401, """
                {"error": {"code": "BAD_REQUEST_ERROR", "description": "Authentication failed"}}""");
        assertThatThrownBy(() -> gateway.findCapturedPayment("order_1"))
                .isInstanceOf(GatewayUnavailableException.class)
                .hasMessageContaining("HTTP 401");

        razorpay.answer(200, "{}");
        assertThatThrownBy(() -> gateway.createOrder(PAYMENT_ID, rupees("10")))
                .isInstanceOf(GatewayUnavailableException.class);

        razorpay.answer(200, "not json");
        assertThatThrownBy(() -> gateway.findOrder(PAYMENT_ID))
                .isInstanceOf(GatewayUnavailableException.class);
    }

    @Test
    void aSlowAnswerIsGivenUpOnAfterTheReadTimeout() {
        razorpay.answerAfter(Duration.ofSeconds(2));
        razorpay.answer(200, """
                {"id": "order_too_late"}""");

        long started = System.nanoTime();
        assertThatThrownBy(() -> gateway.createOrder(PAYMENT_ID, rupees("10")))
                .isInstanceOf(GatewayUnavailableException.class);
        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofMillis(1500));
    }

    @Test
    void aRazorpayThatCannotBeReachedIsUnavailable() throws IOException {
        int closedPort;
        try (ServerSocket socket = new ServerSocket(0)) {
            closedPort = socket.getLocalPort();
        }
        RazorpayPaymentGateway unreachable = gatewayAt("http://127.0.0.1:" + closedPort);

        assertThatThrownBy(() -> unreachable.findCapturedPayment("order_1"))
                .isInstanceOf(GatewayUnavailableException.class);
    }

    private static RazorpayPaymentGateway gatewayAt(String baseUrl) {
        return RazorpayPaymentGateway.create(RestClient.builder(), baseUrl, KEY_ID, KEY_SECRET,
                Duration.ofSeconds(1), Duration.ofMillis(500));
    }
}