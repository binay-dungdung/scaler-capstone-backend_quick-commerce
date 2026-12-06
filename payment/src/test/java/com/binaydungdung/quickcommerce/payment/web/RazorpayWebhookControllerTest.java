package com.binaydungdung.quickcommerce.payment.web;

import com.binaydungdung.quickcommerce.payment.api.GatewayEvent;
import com.binaydungdung.quickcommerce.payment.api.GatewayEventOutcome;
import com.binaydungdung.quickcommerce.payment.api.GatewayName;
import com.binaydungdung.quickcommerce.payment.api.PaymentService;
import com.binaydungdung.quickcommerce.payment.security.RazorpayWebhookSignature;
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

import static com.binaydungdung.quickcommerce.payment.TestPayments.RAZORPAY_WEBHOOK_SECRET;
import static com.binaydungdung.quickcommerce.payment.TestPayments.rupees;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Bodies are shaped like the ones Razorpay sends, trimmed to fewer fields. Every request is signed as Razorpay would
 * sign it, unless a test is about a bad signature.
 */
@WebMvcTest(controllers = RazorpayWebhookController.class, properties = "payment.razorpay.enabled=true")
@AutoConfigureMockMvc(addFilters = false)
@Import(RazorpayWebhookControllerTest.Signing.class)
class RazorpayWebhookControllerTest {

    private static final String EVENT_ID = "KWhZTNcbM3W0tE";
    private static final String CAPTURED = """
            {"entity": "event", "account_id": "acc_BFQ7uQEaa7j2z7", "event": "payment.captured",
             "contains": ["payment"], "payload": {"payment": {"entity": {
               "id": "pay_DESlfW9H8K9uqM", "entity": "payment", "amount": 14950, "currency": "INR",
               "status": "captured", "order_id": "order_DESlLckIVRkHWj", "method": "upi", "captured": true,
               "vpa": "binay@okhdfcbank", "email": "binay@example.com", "notes": [], "fee": 354, "tax": 54,
               "error_code": null, "error_description": null, "created_at": 1765000000}}},
             "created_at": 1765000005}""";
    private static final String FAILED = """
            {"entity": "event", "event": "payment.failed", "contains": ["payment"], "payload": {"payment": {
               "entity": {"id": "pay_DESmXlUEtymFsN", "entity": "payment", "amount": 14950, "currency": "INR",
               "status": "failed", "order_id": "order_DESlLckIVRkHWj", "method": "card", "captured": false,
               "error_code": "BAD_REQUEST_ERROR", "error_description": "Payment was declined by the bank",
               "error_source": "bank", "error_step": "payment_authorization",
               "error_reason": "payment_declined"}}}, "created_at": 1765000005}""";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private RazorpayWebhookSignature signature;
    @MockitoBean
    private PaymentService paymentService;

    @Test
    void aSignedCaptureIsHandedToThePaymentsAsRazorpaysWithRupeesAndTheHeadersEventId() throws Exception {
        when(paymentService.recordGatewayEvent(any(), any())).thenReturn(GatewayEventOutcome.APPLIED);

        mockMvc.perform(signed(CAPTURED))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("APPLIED"));

        verify(paymentService).recordGatewayEvent(GatewayName.RAZORPAY, new GatewayEvent.PaymentCaptured(EVENT_ID,
                "order_DESlLckIVRkHWj", "pay_DESlfW9H8K9uqM", rupees("149.50")));
    }

    @Test
    void aSignedFailedAttemptIsHandedOnWithRazorpaysDescription() throws Exception {
        when(paymentService.recordGatewayEvent(any(), any())).thenReturn(GatewayEventOutcome.DUPLICATE);

        mockMvc.perform(signed(FAILED))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("DUPLICATE"));

        verify(paymentService).recordGatewayEvent(GatewayName.RAZORPAY, new GatewayEvent.PaymentAttemptFailed(
                EVENT_ID, "order_DESlLckIVRkHWj", "pay_DESmXlUEtymFsN", "Payment was declined by the bank"));
    }

    @Test
    void otherEventsAndPaymentsWithoutAnOrderAnswer200SoRazorpayStopsSendingThem() throws Exception {
        mockMvc.perform(signed("""
                        {"entity": "event", "event": "order.paid", "payload": {"payment": {"entity": {
                          "id": "pay_DESlfW9H8K9uqM", "amount": 14950, "currency": "INR",
                          "order_id": "order_DESlLckIVRkHWj"}}}}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("IGNORED"));
        mockMvc.perform(signed("""
                        {"entity": "event", "event": "payment.captured", "payload": {"payment": {"entity": {
                          "id": "pay_DESlfW9H8K9uqM", "amount": 14950, "currency": "INR", "order_id": null}}}}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("IGNORED"));

        verify(paymentService, never()).recordGatewayEvent(any(), any());
    }

    @Test
    void aMissingOrWrongSignatureAnswers401AndNothingIsHandedOn() throws Exception {
        mockMvc.perform(webhook(CAPTURED).header(RazorpayWebhookController.EVENT_ID_HEADER, EVENT_ID))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_SIGNATURE"));
        mockMvc.perform(webhook(CAPTURED)
                        .header(RazorpayWebhookController.EVENT_ID_HEADER, EVENT_ID)
                        .header(RazorpayWebhookController.SIGNATURE_HEADER,
                                signature.sign(CAPTURED.replace("14950", "100"))))
                .andExpect(status().isUnauthorized());

        verify(paymentService, never()).recordGatewayEvent(any(), any());
    }

    @Test
    void aSignedRequestWithoutAnEventIdOrThatIsNotAnEventAnswers400() throws Exception {
        mockMvc.perform(webhook(CAPTURED)
                        .header(RazorpayWebhookController.SIGNATURE_HEADER, signature.sign(CAPTURED)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(signed("not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
        mockMvc.perform(signed("""
                        {"entity": "event", "event": "payment.captured", "payload": {}}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
        mockMvc.perform(signed("""
                        {"entity": "event", "payload": {}}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));

        verify(paymentService, never()).recordGatewayEvent(any(), any());
    }

    private MockHttpServletRequestBuilder signed(String body) {
        return webhook(body)
                .header(RazorpayWebhookController.EVENT_ID_HEADER, EVENT_ID)
                .header(RazorpayWebhookController.SIGNATURE_HEADER, signature.sign(body));
    }

    private static MockHttpServletRequestBuilder webhook(String body) {
        return post(RazorpayWebhookController.PATH).contentType(MediaType.APPLICATION_JSON).content(body);
    }

    @TestConfiguration
    static class Signing {

        @Bean
        RazorpayWebhookSignature razorpayWebhookSignature() {
            return new RazorpayWebhookSignature(RAZORPAY_WEBHOOK_SECRET);
        }
    }
}