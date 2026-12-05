package com.binaydungdung.quickcommerce;

import com.binaydungdung.quickcommerce.identity.api.AccountId;
import com.binaydungdung.quickcommerce.payment.api.PaymentDetails;
import com.binaydungdung.quickcommerce.payment.api.PaymentService;
import com.binaydungdung.quickcommerce.payment.api.StartPaymentCommand;
import com.binaydungdung.quickcommerce.payment.api.StartPaymentFailure;
import com.binaydungdung.quickcommerce.payment.gateway.CapturedPayment;
import com.binaydungdung.quickcommerce.payment.gateway.PaymentGateway;
import com.binaydungdung.quickcommerce.payment.gateway.SimulatedPaymentGateway;
import com.binaydungdung.quickcommerce.payment.security.WebhookSignature;
import com.binaydungdung.quickcommerce.shareddomain.money.Money;
import com.binaydungdung.quickcommerce.shareddomain.outcome.Result;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The payment webhook and the admin lookup through the whole app: security rules, the real database, the simulated
 * gateway and the real signature check. No endpoint starts a payment yet, so a test starts one through the payment
 * module, as ordering will.
 */
class PaymentApiTest extends ServerTestBase {

    private static final RequestPostProcessor PLATFORM_ADMIN = user("binay").roles("PLATFORM_ADMIN");
    private static final RequestPostProcessor STORE_OPERATOR = user("binay").roles("STORE_OPERATOR");

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private PaymentService paymentService;
    @Autowired
    private PaymentGateway gateway;
    @Autowired
    private WebhookSignature signature;

    @Test
    void aPaymentTheCustomerPaidAtTheGatewayIsPaidOnceItsSignedWebhookArrives() throws Exception {
        PaymentDetails payment = startPayment("149.50");
        CapturedPayment captured = ((SimulatedPaymentGateway) gateway).pay(payment.gatewayOrderId());
        String event = """
                {"id": "evt_%s", "type": "payment.captured", "gatewayOrderId": "%s", "gatewayPaymentId": "%s",
                 "amount": 149.50, "currency": "INR"}""".formatted(UUID.randomUUID(), payment.gatewayOrderId(),
                captured.gatewayPaymentId());

        mockMvc.perform(signed(event))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("APPLIED"));
        mockMvc.perform(signed(event))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("DUPLICATE"));

        mockMvc.perform(get("/api/v1/admin/payments").with(PLATFORM_ADMIN)
                        .param("orderId", payment.orderId().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAID"))
                .andExpect(jsonPath("$.gatewayPaymentId").value(captured.gatewayPaymentId()))
                .andExpect(jsonPath("$.amount.amount").value(149.50))
                .andExpect(jsonPath("$.paidAfterEnd").value(false));
    }

    @Test
    void theWebhookNeedsTheGatewaysSignatureNotAnAccessToken() throws Exception {
        PaymentDetails payment = startPayment("20");
        String event = """
                {"id": "evt_%s", "type": "payment.captured", "gatewayOrderId": "%s", "gatewayPaymentId": "pay_forged",
                 "amount": 20, "currency": "INR"}""".formatted(UUID.randomUUID(), payment.gatewayOrderId());

        mockMvc.perform(webhook(event))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_SIGNATURE"));
        mockMvc.perform(webhook(event).with(PLATFORM_ADMIN))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_SIGNATURE"));

        assertThat(paymentService.findByOrderId(payment.orderId()).orElseThrow().status().name())
                .isEqualTo("PENDING");
    }

    @Test
    void onlyPlatformAdminsSeeAnOrdersPayment() throws Exception {
        PaymentDetails payment = startPayment("20");
        String orderId = payment.orderId().toString();

        mockMvc.perform(get("/api/v1/admin/payments").param("orderId", orderId))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/admin/payments").with(STORE_OPERATOR).param("orderId", orderId))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/admin/payments").with(user(UUID.randomUUID().toString()).roles("CUSTOMER"))
                        .param("orderId", orderId))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/admin/payments").with(PLATFORM_ADMIN)
                        .param("orderId", UUID.randomUUID().toString()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PAYMENT_NOT_FOUND"));
    }

    private PaymentDetails startPayment(String amount) {
        Result<PaymentDetails, StartPaymentFailure> started = paymentService.startPayment(new StartPaymentCommand(
                UUID.randomUUID(), new AccountId(UUID.randomUUID()), Money.inr(new BigDecimal(amount))));
        return ((Result.Success<PaymentDetails, StartPaymentFailure>) started).value();
    }

    private MockHttpServletRequestBuilder signed(String body) {
        Instant now = Instant.now();
        return webhook(body)
                .header("X-Webhook-Timestamp", String.valueOf(now.getEpochSecond()))
                .header("X-Webhook-Signature", signature.sign(now, body));
    }

    private static MockHttpServletRequestBuilder webhook(String body) {
        return post("/api/v1/payments/webhook").contentType(MediaType.APPLICATION_JSON).content(body);
    }
}