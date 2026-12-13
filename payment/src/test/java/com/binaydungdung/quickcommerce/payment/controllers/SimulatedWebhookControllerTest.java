package com.binaydungdung.quickcommerce.payment.controllers;

import com.binaydungdung.quickcommerce.payment.api.GatewayEvent;
import com.binaydungdung.quickcommerce.payment.api.GatewayEventOutcome;
import com.binaydungdung.quickcommerce.payment.api.GatewayName;
import com.binaydungdung.quickcommerce.payment.api.PaymentService;
import com.binaydungdung.quickcommerce.payment.api.RefundId;
import com.binaydungdung.quickcommerce.payment.security.SimulatedWebhookSignature;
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
import static com.binaydungdung.quickcommerce.payment.TestPayments.WEBHOOK_SECRET;
import static com.binaydungdung.quickcommerce.payment.TestPayments.rupees;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Every request is signed as the simulated gateway would sign it, unless a test is about a bad signature. */
@WebMvcTest(controllers = SimulatedWebhookController.class, properties = "payment.simulated.enabled=true")
@AutoConfigureMockMvc(addFilters = false)
@Import(SimulatedWebhookControllerTest.Signing.class)
class SimulatedWebhookControllerTest {

    private static final RefundId REFUND_ID = new RefundId(UUID.fromString("1b2c3d4e-5f6a-4b7c-8d9e-0f1a2b3c4d5e"));
    private static final String CAPTURED = """
            {"id": "evt_1", "type": "payment.captured", "gatewayOrderId": "order_1", "gatewayPaymentId": "pay_1",
             "amount": 149.50, "currency": "INR", "method": "upi"}""";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private SimulatedWebhookSignature signature;
    @MockitoBean
    private PaymentService paymentService;

    @Test
    void aSignedCaptureIsHandedToThePaymentsWithTheOutcome() throws Exception {
        when(paymentService.recordGatewayEvent(any(), any())).thenReturn(GatewayEventOutcome.APPLIED);

        mockMvc.perform(signed(CAPTURED))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("APPLIED"));

        verify(paymentService).recordGatewayEvent(GatewayName.SIMULATED,
                new GatewayEvent.PaymentCaptured("evt_1", "order_1", "pay_1", rupees("149.50")));
    }

    @Test
    void aSignedFailedAttemptIsHandedOnWithItsReason() throws Exception {
        when(paymentService.recordGatewayEvent(any(), any())).thenReturn(GatewayEventOutcome.DUPLICATE);

        mockMvc.perform(signed("""
                        {"id": "evt_2", "type": "payment.failed", "gatewayOrderId": "order_1",
                         "gatewayPaymentId": "pay_2", "failureReason": "Card declined by the bank"}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("DUPLICATE"));

        verify(paymentService).recordGatewayEvent(GatewayName.SIMULATED,
                new GatewayEvent.PaymentAttemptFailed("evt_2", "order_1", "pay_2", "Card declined by the bank"));
    }

    @Test
    void anEventTypeWeDoNotActOnAnswers200SoTheGatewayStopsSendingIt() throws Exception {
        mockMvc.perform(signed("""
                        {"id": "evt_3", "type": "order.paid", "gatewayOrderId": "order_1"}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("IGNORED"));

        verify(paymentService, never()).recordGatewayEvent(any(), any());
    }

    @Test
    void aMissingWrongOrOldSignatureAnswers401AndNothingIsHandedOn() throws Exception {
        String timestamp = String.valueOf(NOW.getEpochSecond());
        String old = String.valueOf(NOW.minus(Duration.ofMinutes(6)).getEpochSecond());

        mockMvc.perform(webhook(CAPTURED))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_SIGNATURE"));
        mockMvc.perform(webhook(CAPTURED)
                        .header(SimulatedWebhookController.TIMESTAMP_HEADER, timestamp)
                        .header(SimulatedWebhookController.SIGNATURE_HEADER,
                                signature.sign(NOW, CAPTURED.replace("149.50", "1.50"))))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(webhook(CAPTURED)
                        .header(SimulatedWebhookController.TIMESTAMP_HEADER, old)
                        .header(SimulatedWebhookController.SIGNATURE_HEADER,
                                signature.sign(NOW.minus(Duration.ofMinutes(6)), CAPTURED)))
                .andExpect(status().isUnauthorized());

        verify(paymentService, never()).recordGatewayEvent(any(), any());
    }

    @Test
    void aSignedBodyThatIsNotAnEventOrMissesAFieldAnswers400() throws Exception {
        mockMvc.perform(signed("not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
        mockMvc.perform(signed("""
                        {"id": "evt_4", "type": "payment.captured", "gatewayOrderId": "order_1",
                         "gatewayPaymentId": "pay_1"}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(signed("""
                        {"type": "payment.failed", "gatewayOrderId": "order_1", "gatewayPaymentId": "pay_1"}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        verify(paymentService, never()).recordGatewayEvent(any(), any());
    }

    @Test
    void aSignedRefundEventIsHandedOnWithOurRefundIdAndRound() throws Exception {
        when(paymentService.recordGatewayEvent(any(), any())).thenReturn(GatewayEventOutcome.APPLIED);

        mockMvc.perform(signed("""
                        {"id": "evt_4", "type": "refund.processed", "refundId": "%s", "refundRound": 1,
                         "gatewayRefundId": "sim_refund_1"}""".formatted(REFUND_ID.value())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("APPLIED"));
        mockMvc.perform(signed("""
                        {"id": "evt_5", "type": "refund.failed", "refundId": "%s", "refundRound": 1,
                         "gatewayRefundId": "sim_refund_1", "failureReason": "account closed"}"""
                        .formatted(REFUND_ID.value())))
                .andExpect(status().isOk());
        mockMvc.perform(signed("""
                        {"id": "evt_6", "type": "refund.failed", "gatewayRefundId": "sim_refund_1"}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        verify(paymentService).recordGatewayEvent(GatewayName.SIMULATED,
                new GatewayEvent.RefundSucceeded("evt_4", REFUND_ID, 1, "sim_refund_1"));
        verify(paymentService).recordGatewayEvent(GatewayName.SIMULATED,
                new GatewayEvent.RefundFailed("evt_5", REFUND_ID, 1, "sim_refund_1", "account closed"));
    }

    private MockHttpServletRequestBuilder signed(String body) {
        return webhook(body)
                .header(SimulatedWebhookController.TIMESTAMP_HEADER, String.valueOf(NOW.getEpochSecond()))
                .header(SimulatedWebhookController.SIGNATURE_HEADER, signature.sign(NOW, body));
    }

    private static MockHttpServletRequestBuilder webhook(String body) {
        return post(SimulatedWebhookController.PATH).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    @TestConfiguration
    static class Signing {

        @Bean
        SimulatedWebhookSignature webhookSignature(MovableClock clock) {
            return new SimulatedWebhookSignature(WEBHOOK_SECRET, Duration.ofMinutes(5), clock);
        }
    }
}