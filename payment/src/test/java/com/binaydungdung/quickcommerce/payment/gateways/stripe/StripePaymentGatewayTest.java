package com.binaydungdung.quickcommerce.payment.gateways.stripe;

import com.binaydungdung.quickcommerce.payment.api.GatewayName;
import com.binaydungdung.quickcommerce.payment.api.PaymentId;
import com.binaydungdung.quickcommerce.payment.gateways.CapturedPayment;
import com.binaydungdung.quickcommerce.payment.gateways.GatewayOrder;
import com.binaydungdung.quickcommerce.payment.gateways.GatewayUnavailableException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.net.ServerSocket;
import java.time.Duration;
import java.util.UUID;

import static com.binaydungdung.quickcommerce.payment.TestPayments.rupees;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StripePaymentGatewayTest {

    private static final String SECRET_KEY = "sk_test_4eC39HqLyjWDarjtT1zdp7dc";
    private static final String API_VERSION = "2026-11-18.endive";
    private static final PaymentId PAYMENT_ID = new PaymentId(UUID.fromString("5e4d3c2b-1a09-4f8e-9d7c-6b5a4f3e2d1c"));
    private static final String CLIENT_SECRET = "pi_3MtwBwLkdIwHu7ix28a3tqPa_secret_YrKJUKribcBjcG8HVhfZluoGH";
    private static final String SUCCEEDED = """
            {"id": "pi_3MtwBwLkdIwHu7ix28a3tqPa", "object": "payment_intent", "amount": 14950,
             "amount_received": 14950, "currency": "inr", "status": "succeeded",
             "client_secret": "pi_3MtwBwLkdIwHu7ix28a3tqPa_secret_YrKJUKribcBjcG8HVhfZluoGH",
             "latest_charge": "ch_3MtwBwLkdIwHu7ix28a3tqPb", "last_payment_error": null,
             "metadata": {"payment_id": "5e4d3c2b-1a09-4f8e-9d7c-6b5a4f3e2d1c"}}""";

    private FakeStripe stripe;
    private StripePaymentGateway gateway;

    @BeforeEach
    void startStripe() throws IOException {
        stripe = new FakeStripe();
        gateway = gatewayAt(stripe.baseUrl());
    }

    @AfterEach
    void stopStripe() {
        stripe.close();
    }

    @Test
    void aPaymentIntentIsCreatedForTheAmountInPaiseWithOurPaymentIdAsItsIdempotencyKeyAndMetadata() {
        stripe.answer(200, """
                {"id": "pi_3MtwBwLkdIwHu7ix28a3tqPa", "object": "payment_intent", "amount": 14950,
                 "amount_received": 0, "currency": "inr", "status": "requires_payment_method",
                 "client_secret": "pi_3MtwBwLkdIwHu7ix28a3tqPa_secret_YrKJUKribcBjcG8HVhfZluoGH",
                 "latest_charge": null, "metadata": {"payment_id": "5e4d3c2b-1a09-4f8e-9d7c-6b5a4f3e2d1c"}}""");

        GatewayOrder order = gateway.createOrder(PAYMENT_ID, rupees("149.50"));

        assertThat(gateway.name()).isEqualTo(GatewayName.STRIPE);
        assertThat(order).isEqualTo(new GatewayOrder("pi_3MtwBwLkdIwHu7ix28a3tqPa", CLIENT_SECRET));
        assertThat(order.toString()).doesNotContain(CLIENT_SECRET);
        FakeStripe.Request request = stripe.lastRequest();
        assertThat(request.method()).isEqualTo("POST");
        assertThat(request.uri()).isEqualTo("/v1/payment_intents");
        assertThat(request.header("Authorization")).isEqualTo("Bearer " + SECRET_KEY);
        assertThat(request.header("Stripe-Version")).isEqualTo(API_VERSION);
        assertThat(request.header("Idempotency-Key")).isEqualTo("payment-intent-" + PAYMENT_ID.value());
        assertThat(request.header("Content-Type")).startsWith("application/x-www-form-urlencoded");
        assertThat(request.form())
                .containsEntry("amount", "14950")
                .containsEntry("currency", "inr")
                .containsEntry("automatic_payment_methods[enabled]", "true")
                .containsEntry("metadata[payment_id]", PAYMENT_ID.value().toString());
    }

    @Test
    void creatingThePaymentIntentAgainForTheSamePaymentSendsTheSameIdempotencyKey() {
        stripe.answer(200, SUCCEEDED);

        gateway.createOrder(PAYMENT_ID, rupees("149.50"));
        String first = stripe.lastRequest().header("Idempotency-Key");
        gateway.createOrder(PAYMENT_ID, rupees("149.50"));

        assertThat(stripe.lastRequest().header("Idempotency-Key")).isEqualTo(first);
        assertThat(gateway.findOrder(PAYMENT_ID)).isEmpty();
    }

    @Test
    void aPaymentIntentAnsweredWithoutItsClientSecretCannotBePaidSoTheGatewayIsUnavailable() {
        stripe.answer(200, """
                {"id": "pi_3MtwBwLkdIwHu7ix28a3tqPa", "amount": 14950, "amount_received": 0, "currency": "inr",
                 "status": "requires_payment_method", "client_secret": null}""");

        assertThatThrownBy(() -> gateway.createOrder(PAYMENT_ID, rupees("149.50")))
                .isInstanceOf(GatewayUnavailableException.class)
                .hasMessageContaining("without its client secret");
    }

    @Test
    void closingAnOrderCancelsThePaymentIntentAsAbandoned() {
        stripe.answer(200, """
                {"id": "pi_3MtwBwLkdIwHu7ix28a3tqPa", "object": "payment_intent", "status": "canceled",
                 "cancellation_reason": "abandoned"}""");

        gateway.closeOrder("pi_3MtwBwLkdIwHu7ix28a3tqPa");

        FakeStripe.Request request = stripe.lastRequest();
        assertThat(request.method()).isEqualTo("POST");
        assertThat(request.uri()).isEqualTo("/v1/payment_intents/pi_3MtwBwLkdIwHu7ix28a3tqPa/cancel");
        assertThat(request.header("Authorization")).isEqualTo("Bearer " + SECRET_KEY);
        assertThat(request.header("Stripe-Version")).isEqualTo(API_VERSION);
        assertThat(request.form()).containsEntry("cancellation_reason", "abandoned");
    }

    @Test
    void aPaymentIntentThatIsAlreadyCanceledOrSucceededIsLeftAsItIs() {
        stripe.answer(400, """
                {"error": {"type": "invalid_request_error", "code": "payment_intent_unexpected_state",
                 "message": "You cannot cancel this PaymentIntent because it has a status of succeeded."}}""");

        gateway.closeOrder("pi_3MtwBwLkdIwHu7ix28a3tqPa");

        assertThat(stripe.lastRequest().uri()).isEqualTo("/v1/payment_intents/pi_3MtwBwLkdIwHu7ix28a3tqPa/cancel");
    }

    @Test
    void aPaymentIntentThatCannotBeCancelledForAnotherReasonIsTriedAgainLater() {
        stripe.answer(404, """
                {"error": {"type": "invalid_request_error", "code": "resource_missing",
                 "message": "No such payment_intent: 'pi_1'"}}""");
        assertThatThrownBy(() -> gateway.closeOrder("pi_1"))
                .isInstanceOf(GatewayUnavailableException.class)
                .hasMessageContaining("HTTP 404");

        stripe.answer(400, """
                {"error": {"type": "invalid_request_error", "code": "parameter_invalid_empty"}}""");
        assertThatThrownBy(() -> gateway.closeOrder("pi_1"))
                .isInstanceOf(GatewayUnavailableException.class)
                .hasMessageContaining("HTTP 400");

        stripe.answer(500, "not json");
        assertThatThrownBy(() -> gateway.closeOrder("pi_1"))
                .isInstanceOf(GatewayUnavailableException.class)
                .hasMessageContaining("HTTP 500");
    }

    @Test
    void aSucceededPaymentIntentHasItsLatestChargeAsTheCapturedPayment() {
        stripe.answer(200, SUCCEEDED);

        assertThat(gateway.findCapturedPayment("pi_3MtwBwLkdIwHu7ix28a3tqPa"))
                .contains(new CapturedPayment("ch_3MtwBwLkdIwHu7ix28a3tqPb", rupees("149.50")));
        assertThat(stripe.lastRequest().method()).isEqualTo("GET");
        assertThat(stripe.lastRequest().uri()).isEqualTo("/v1/payment_intents/pi_3MtwBwLkdIwHu7ix28a3tqPa");
        assertThat(stripe.lastRequest().header("Stripe-Version")).isEqualTo(API_VERSION);
    }

    @Test
    void aPaymentIntentThatFailedOrIsStillBeingPaidHasNoCapturedPayment() {
        stripe.answer(200, """
                {"id": "pi_1", "amount": 14950, "amount_received": 0, "currency": "inr",
                 "status": "requires_payment_method", "latest_charge": "ch_1",
                 "last_payment_error": {"charge": "ch_1", "code": "card_declined", "decline_code": "generic_decline",
                   "message": "Your card was declined."}}""");
        assertThat(gateway.findCapturedPayment("pi_1")).isEmpty();

        stripe.answer(200, """
                {"id": "pi_1", "amount": 14950, "amount_received": 0, "currency": "inr", "status": "processing",
                 "latest_charge": "ch_2"}""");
        assertThat(gateway.findCapturedPayment("pi_1")).isEmpty();
    }

    @Test
    void aServerErrorAWrongKeyABusyKeyOrAnAnswerWithoutAnIdMeanTheGatewayIsUnavailable() {
        stripe.answer(500, """
                {"error": {"type": "api_error", "message": "An unknown error occurred"}}""");
        assertThatThrownBy(() -> gateway.createOrder(PAYMENT_ID, rupees("10")))
                .isInstanceOf(GatewayUnavailableException.class)
                .hasMessageContaining("HTTP 500");

        stripe.answer(401, """
                {"error": {"type": "invalid_request_error", "message": "Invalid API Key provided: sk_test_****"}}""");
        assertThatThrownBy(() -> gateway.findCapturedPayment("pi_1"))
                .isInstanceOf(GatewayUnavailableException.class)
                .hasMessageContaining("HTTP 401");

        stripe.answer(409, """
                {"error": {"type": "idempotency_error", "message": "There is currently another in-progress request
                 using this Stripe-Idempotency-Key"}}""");
        assertThatThrownBy(() -> gateway.createOrder(PAYMENT_ID, rupees("10")))
                .isInstanceOf(GatewayUnavailableException.class)
                .hasMessageContaining("HTTP 409");

        stripe.answer(200, "{}");
        assertThatThrownBy(() -> gateway.createOrder(PAYMENT_ID, rupees("10")))
                .isInstanceOf(GatewayUnavailableException.class);

        stripe.answer(200, "not json");
        assertThatThrownBy(() -> gateway.findCapturedPayment("pi_1"))
                .isInstanceOf(GatewayUnavailableException.class);
    }

    @Test
    void aSucceededPaymentIntentWithoutItsChargeIsNotTakenAsPaid() {
        stripe.answer(200, """
                {"id": "pi_1", "amount": 14950, "amount_received": 14950, "currency": "inr", "status": "succeeded",
                 "latest_charge": null}""");

        assertThatThrownBy(() -> gateway.findCapturedPayment("pi_1"))
                .isInstanceOf(GatewayUnavailableException.class);
    }

    @Test
    void aSlowAnswerIsGivenUpOnAfterTheReadTimeout() {
        stripe.answerAfter(Duration.ofSeconds(2));
        stripe.answer(200, SUCCEEDED);

        long started = System.nanoTime();
        assertThatThrownBy(() -> gateway.createOrder(PAYMENT_ID, rupees("10")))
                .isInstanceOf(GatewayUnavailableException.class);
        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofMillis(1500));
    }

    @Test
    void aStripeThatCannotBeReachedIsUnavailable() throws IOException {
        int closedPort;
        try (ServerSocket socket = new ServerSocket(0)) {
            closedPort = socket.getLocalPort();
        }
        StripePaymentGateway unreachable = gatewayAt("http://127.0.0.1:" + closedPort);

        assertThatThrownBy(() -> unreachable.findCapturedPayment("pi_1"))
                .isInstanceOf(GatewayUnavailableException.class);
    }

    private static StripePaymentGateway gatewayAt(String baseUrl) {
        return StripePaymentGateway.create(RestClient.builder(), baseUrl, SECRET_KEY, API_VERSION,
                Duration.ofSeconds(1), Duration.ofMillis(500));
    }
}
