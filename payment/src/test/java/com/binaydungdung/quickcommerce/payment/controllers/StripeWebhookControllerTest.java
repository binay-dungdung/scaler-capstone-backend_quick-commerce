package com.binaydungdung.quickcommerce.payment.controllers;

import com.binaydungdung.quickcommerce.payment.api.GatewayEvent;
import com.binaydungdung.quickcommerce.payment.api.GatewayEventOutcome;
import com.binaydungdung.quickcommerce.payment.api.GatewayName;
import com.binaydungdung.quickcommerce.payment.api.PaymentService;
import com.binaydungdung.quickcommerce.payment.api.RefundId;
import com.binaydungdung.quickcommerce.payment.security.StripeWebhookSignature;
import com.binaydungdung.quickcommerce.shared.testing.MovableClock;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Duration;
import java.util.UUID;

import static com.binaydungdung.quickcommerce.payment.TestPayments.NOW;
import static com.binaydungdung.quickcommerce.payment.TestPayments.STRIPE_WEBHOOK_SECRET;
import static com.binaydungdung.quickcommerce.payment.TestPayments.rupees;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Bodies are shaped like the ones Stripe sends, trimmed to fewer fields. Every request is signed as Stripe would sign
 * it at {@link com.binaydungdung.quickcommerce.payment.TestPayments#NOW}, which is the time on the controller's clock,
 * unless a test is about a bad or old signature.
 */
@WebMvcTest(controllers = StripeWebhookController.class, properties = "payment.stripe.enabled=true")
@AutoConfigureMockMvc(addFilters = false)
@Import(StripeWebhookControllerTest.Signing.class)
class StripeWebhookControllerTest {

    private static final RefundId REFUND_ID = new RefundId(UUID.fromString("1b2c3d4e-5f6a-4b7c-8d9e-0f1a2b3c4d5e"));
    private static final String SUCCEEDED = """
            {"id": "evt_3MtwBwLkdIwHu7ix0ZzYKb1Q", "object": "event", "api_version": "2026-11-18.endive",
             "type": "payment_intent.succeeded", "livemode": false, "data": {"object": {
               "id": "pi_3MtwBwLkdIwHu7ix28a3tqPa", "object": "payment_intent", "amount": 14950,
               "amount_received": 14950, "currency": "inr", "status": "succeeded",
               "latest_charge": "ch_3MtwBwLkdIwHu7ix28a3tqPb", "last_payment_error": null,
               "payment_method": "pm_1MtwBwLkdIwHu7ixVOdLtZoN", "description": "Payment 5e4d3c2b",
               "metadata": {"payment_id": "5e4d3c2b-1a09-4f8e-9d7c-6b5a4f3e2d1c"}}},
             "created": 1765000005}""";
    private static final String FAILED = """
            {"id": "evt_3MtwBwLkdIwHu7ix0ZzYKb2R", "object": "event", "type": "payment_intent.payment_failed",
             "data": {"object": {"id": "pi_3MtwBwLkdIwHu7ix28a3tqPa", "object": "payment_intent",
               "amount": 14950, "amount_received": 0, "currency": "inr", "status": "requires_payment_method",
               "latest_charge": "ch_3MtwBwLkdIwHu7ix1aBcDeFg", "last_payment_error": {
                 "type": "card_error", "code": "card_declined", "decline_code": "insufficient_funds",
                 "charge": "ch_3MtwBwLkdIwHu7ix1aBcDeFg", "message": "Your card has insufficient funds."},
               "metadata": {"payment_id": "5e4d3c2b-1a09-4f8e-9d7c-6b5a4f3e2d1c"}}}}""";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private StripeWebhookSignature signature;
    @MockitoBean
    private PaymentService paymentService;

    @Test
    void aSignedSuccessIsHandedToThePaymentsAsStripesWithTheChargeAndRupees() throws Exception {
        when(paymentService.recordGatewayEvent(any(), any())).thenReturn(GatewayEventOutcome.APPLIED);

        mockMvc.perform(signed(SUCCEEDED))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("APPLIED"));

        verify(paymentService).recordGatewayEvent(GatewayName.STRIPE, new GatewayEvent.PaymentCaptured(
                "evt_3MtwBwLkdIwHu7ix0ZzYKb1Q", "pi_3MtwBwLkdIwHu7ix28a3tqPa", "ch_3MtwBwLkdIwHu7ix28a3tqPb",
                rupees("149.50")));
    }

    @Test
    void aSignedFailedAttemptIsHandedOnWithTheFailedChargeAndStripesMessage() throws Exception {
        when(paymentService.recordGatewayEvent(any(), any())).thenReturn(GatewayEventOutcome.DUPLICATE);

        mockMvc.perform(signed(FAILED))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("DUPLICATE"));

        verify(paymentService).recordGatewayEvent(GatewayName.STRIPE, new GatewayEvent.PaymentAttemptFailed(
                "evt_3MtwBwLkdIwHu7ix0ZzYKb2R", "pi_3MtwBwLkdIwHu7ix28a3tqPa", "ch_3MtwBwLkdIwHu7ix1aBcDeFg",
                "Your card has insufficient funds."));
    }

    @Test
    void anAttemptThatFailedBeforeAChargeWasMadeIsReportedAgainstThePaymentIntent() throws Exception {
        when(paymentService.recordGatewayEvent(any(), any())).thenReturn(GatewayEventOutcome.APPLIED);

        mockMvc.perform(signed("""
                        {"id": "evt_1", "type": "payment_intent.payment_failed", "data": {"object": {
                          "id": "pi_1", "amount": 14950, "currency": "inr", "status": "requires_payment_method",
                          "last_payment_error": {"type": "card_error", "code": "payment_intent_authentication_failure"},
                          "metadata": {"payment_id": "5e4d3c2b-1a09-4f8e-9d7c-6b5a4f3e2d1c"}}}}"""))
                .andExpect(status().isOk());

        verify(paymentService).recordGatewayEvent(GatewayName.STRIPE, new GatewayEvent.PaymentAttemptFailed(
                "evt_1", "pi_1", "pi_1", "payment_intent_authentication_failure"));
    }

    @Test
    void otherEventsAndPaymentIntentsWeDidNotCreateAnswer200SoStripeStopsSendingThem() throws Exception {
        mockMvc.perform(signed("""
                        {"id": "evt_1", "type": "charge.succeeded", "data": {"object": {"id": "ch_1"}}}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("IGNORED"));
        mockMvc.perform(signed(SUCCEEDED.replace("\"payment_id\"", "\"link_id\"")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("IGNORED"));

        verify(paymentService, never()).recordGatewayEvent(any(), any());
    }

    @Test
    void aMissingWrongOrOldSignatureAnswers401AndNothingIsHandedOn() throws Exception {
        mockMvc.perform(webhook(SUCCEEDED))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_SIGNATURE"));
        mockMvc.perform(webhook(SUCCEEDED).header(StripeWebhookController.SIGNATURE_HEADER,
                        signature.sign(NOW, SUCCEEDED.replace("14950", "100"))))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(webhook(SUCCEEDED).header(StripeWebhookController.SIGNATURE_HEADER,
                        signature.sign(NOW.minus(Duration.ofMinutes(6)), SUCCEEDED)))
                .andExpect(status().isUnauthorized());

        verify(paymentService, never()).recordGatewayEvent(any(), any());
    }

    @Test
    void aSignedRequestThatIsNotAUsableEventAnswers400() throws Exception {
        mockMvc.perform(signed("not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
        mockMvc.perform(signed("""
                        {"type": "payment_intent.succeeded", "data": {"object": {"id": "pi_1"}}}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(signed("""
                        {"id": "evt_1", "type": "payment_intent.succeeded", "data": {}}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(signed(SUCCEEDED.replace("\"ch_3MtwBwLkdIwHu7ix28a3tqPb\"", "null")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        verify(paymentService, never()).recordGatewayEvent(any(), any());
    }

    @Test
    void aRefundThatSucceededOrFailedIsHandedOnWithOurRefundIdAndRound() throws Exception {
        when(paymentService.recordGatewayEvent(any(), any())).thenReturn(GatewayEventOutcome.APPLIED);

        mockMvc.perform(signed(refundEvent("evt_r1", "refund.updated", "succeeded", null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("APPLIED"));
        mockMvc.perform(signed(refundEvent("evt_r2", "refund.failed", "failed", "\"expired_or_canceled_card\"")))
                .andExpect(status().isOk());

        verify(paymentService).recordGatewayEvent(GatewayName.STRIPE,
                new GatewayEvent.RefundSucceeded("evt_r1", REFUND_ID, 1, "re_3MtwBwLkdIwHu7ix0vZmRzLq"));
        verify(paymentService).recordGatewayEvent(GatewayName.STRIPE, new GatewayEvent.RefundFailed(
                "evt_r2", REFUND_ID, 1, "re_3MtwBwLkdIwHu7ix0vZmRzLq", "expired_or_canceled_card"));
    }

    @Test
    void aRefundStillOnItsWayOrMadeInTheDashboardChangesNothing() throws Exception {
        mockMvc.perform(signed(refundEvent("evt_r3", "refund.updated", "pending", null)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("IGNORED"));
        mockMvc.perform(signed(refundEvent("evt_r4", "refund.updated", "succeeded", null)
                        .replace("\"refund_id\"", "\"note\"")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("IGNORED"));

        verify(paymentService, never()).recordGatewayEvent(any(), any());
    }

    private static String refundEvent(String eventId, String type, String status, String failureReason) {
        return """
                {"id": "%s", "object": "event", "type": "%s", "data": {"object": {
                  "id": "re_3MtwBwLkdIwHu7ix0vZmRzLq", "object": "refund", "amount": 14950, "currency": "inr",
                  "charge": "ch_3MtwBwLkdIwHu7ix28a3tqPb", "status": "%s", "failure_reason": %s,
                  "metadata": {"refund_id": "%s", "refund_round": "1"}}}}""".formatted(eventId, type, status,
                failureReason, REFUND_ID.value());
    }

    private MockHttpServletRequestBuilder signed(String body) {
        return webhook(body).header(StripeWebhookController.SIGNATURE_HEADER, signature.sign(NOW, body));
    }

    private static MockHttpServletRequestBuilder webhook(String body) {
        return post(StripeWebhookController.PATH).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    @TestConfiguration
    static class Signing {

        @Bean
        StripeWebhookSignature stripeWebhookSignature() {
            return new StripeWebhookSignature(STRIPE_WEBHOOK_SECRET, Duration.ofMinutes(5), new MovableClock(NOW));
        }
    }
}
