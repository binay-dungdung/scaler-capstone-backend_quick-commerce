package com.binaydungdung.quickcommerce.payment;

import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.ordering.OrderingApiTest;
import com.binaydungdung.quickcommerce.payment.api.PaymentDetails;
import com.binaydungdung.quickcommerce.payment.api.PaymentService;
import com.binaydungdung.quickcommerce.payment.api.StartPaymentCommand;
import com.binaydungdung.quickcommerce.payment.api.StartPaymentFailure;
import com.binaydungdung.quickcommerce.payment.gateways.CapturedPayment;
import com.binaydungdung.quickcommerce.payment.gateways.SimulatedPaymentGateway;
import com.binaydungdung.quickcommerce.payment.security.RazorpayWebhookSignature;
import com.binaydungdung.quickcommerce.payment.security.SimulatedWebhookSignature;
import com.binaydungdung.quickcommerce.payment.security.StripeWebhookSignature;
import com.binaydungdung.quickcommerce.shared.domain.money.Money;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import com.binaydungdung.quickcommerce.support.ServerTestBase;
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
 * The payment webhooks and the admin lookup through the whole app: security rules, the real database, the simulated
 * gateway for new payments and the real signature checks. A test starts a payment through the payment module, for an
 * order id that ordering does not have, so ordering's listener leaves it alone. {@link OrderingApiTest} pays real
 * orders.
 */
class PaymentApiTest extends ServerTestBase {

    private static final RequestPostProcessor PLATFORM_ADMIN = user("binay").roles("PLATFORM_ADMIN");
    private static final RequestPostProcessor STORE_OPERATOR = user("binay").roles("STORE_OPERATOR");

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private PaymentService paymentService;
    @Autowired
    private SimulatedPaymentGateway gateway;
    @Autowired
    private SimulatedWebhookSignature signature;
    @Autowired
    private RazorpayWebhookSignature razorpaySignature;
    @Autowired
    private StripeWebhookSignature stripeSignature;

    @Test
    void aPaymentTheCustomerPaidAtTheGatewayIsPaidOnceItsSignedWebhookArrives() throws Exception {
        PaymentDetails payment = startPayment("149.50");
        CapturedPayment captured = gateway.pay(payment.gatewayOrderId());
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
                .andExpect(jsonPath("$.gateway").value("SIMULATED"))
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
    void razorpaysWebhookIsOpenToSignedRequestsAndCannotPayAnotherGatewaysOrder() throws Exception {
        PaymentDetails payment = startPayment("20");
        String event = """
                {"entity": "event", "event": "payment.captured", "payload": {"payment": {"entity": {
                  "id": "pay_%s", "amount": 2000, "currency": "INR", "status": "captured", "captured": true,
                  "order_id": "%s"}}}}""".formatted(UUID.randomUUID().toString().replace("-", ""),
                payment.gatewayOrderId());

        mockMvc.perform(razorpayWebhook(event).header("X-Razorpay-Event-Id", "evt_" + UUID.randomUUID()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_SIGNATURE"));
        mockMvc.perform(razorpayWebhook(event)
                        .header("X-Razorpay-Event-Id", "evt_" + UUID.randomUUID())
                        .header("X-Razorpay-Signature", razorpaySignature.sign(event)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("IGNORED"));

        assertThat(paymentService.findByOrderId(payment.orderId()).orElseThrow().status().name())
                .isEqualTo("PENDING");
    }

    @Test
    void stripesWebhookIsOpenToSignedRequestsAndCannotPayAnotherGatewaysOrder() throws Exception {
        PaymentDetails payment = startPayment("20");
        String event = """
                {"id": "evt_%s", "object": "event", "type": "payment_intent.succeeded", "data": {"object": {
                  "id": "%s", "object": "payment_intent", "amount": 2000, "amount_received": 2000,
                  "currency": "inr", "status": "succeeded", "latest_charge": "ch_%s",
                  "metadata": {"payment_id": "%s"}}}}""".formatted(UUID.randomUUID().toString().replace("-", ""),
                payment.gatewayOrderId(), UUID.randomUUID().toString().replace("-", ""), payment.id().value());

        mockMvc.perform(stripeWebhook(event))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_SIGNATURE"));
        mockMvc.perform(stripeWebhook(event)
                        .header("Stripe-Signature", stripeSignature.sign(Instant.now(), event)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.outcome").value("IGNORED"));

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
        return post("/api/v1/payments/webhooks/simulated").contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private static MockHttpServletRequestBuilder razorpayWebhook(String body) {
        return post("/api/v1/payments/webhooks/razorpay").contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private static MockHttpServletRequestBuilder stripeWebhook(String body) {
        return post("/api/v1/payments/webhooks/stripe").contentType(MediaType.APPLICATION_JSON).content(body);
    }
}