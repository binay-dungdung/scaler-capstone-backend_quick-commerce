package com.binaydungdung.quickcommerce.payment.service;

import com.binaydungdung.quickcommerce.payment.MovableClock;
import com.binaydungdung.quickcommerce.payment.TestPayments;
import com.binaydungdung.quickcommerce.payment.TestPostgres;
import com.binaydungdung.quickcommerce.payment.api.GatewayEvent;
import com.binaydungdung.quickcommerce.payment.api.GatewayEventOutcome;
import com.binaydungdung.quickcommerce.payment.api.GatewayName;
import com.binaydungdung.quickcommerce.payment.api.PaymentDetails;
import com.binaydungdung.quickcommerce.payment.api.PaymentService;
import com.binaydungdung.quickcommerce.payment.api.PaymentStatus;
import com.binaydungdung.quickcommerce.payment.api.StartPaymentCommand;
import com.binaydungdung.quickcommerce.payment.api.StartPaymentFailure;
import com.binaydungdung.quickcommerce.payment.config.PaymentConfiguration;
import com.binaydungdung.quickcommerce.payment.gateway.GatewayOrder;
import com.binaydungdung.quickcommerce.payment.gateway.GatewayUnavailableException;
import com.binaydungdung.quickcommerce.payment.gateway.razorpay.RazorpayPaymentGateway;
import com.binaydungdung.quickcommerce.payment.gateway.stripe.StripePaymentGateway;
import com.binaydungdung.quickcommerce.shareddomain.outcome.Result;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

import static com.binaydungdung.quickcommerce.payment.TestPayments.NOW;
import static com.binaydungdung.quickcommerce.payment.TestPayments.newOrderPayment;
import static com.binaydungdung.quickcommerce.payment.TestPayments.rupees;
import static com.binaydungdung.quickcommerce.payment.service.PaymentServiceDatabaseTest.newEventId;
import static com.binaydungdung.quickcommerce.payment.service.PaymentServiceDatabaseTest.started;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Razorpay opens new payments and Stripe is the fallback, both played by mocks. A gateway's circuit opens after 2
 * failures in a row, for 30 seconds. Each test gets a new app context, so every test starts with both circuits closed.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({DefaultPaymentService.class, DefaultRefundService.class, PaymentConfiguration.class,
        RecordingPaymentListener.class})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class PaymentFailoverDatabaseTest {

    @MockitoBean
    private RazorpayPaymentGateway razorpay;
    @MockitoBean
    private StripePaymentGateway stripe;
    @Autowired
    private PaymentService paymentService;
    @Autowired
    private DefaultPaymentService payments;
    @Autowired
    private MovableClock clock;
    @Autowired
    private MeterRegistry meters;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        TestPostgres.register(registry);
        registry.add("payment.new-payments-gateway", () -> "RAZORPAY");
        registry.add("payment.fallback-gateways", () -> "STRIPE");
        registry.add("payment.circuit-breaker.failures-to-open", () -> "2");
        registry.add("payment.circuit-breaker.open-for", () -> "PT30S");
        registry.add("payment.razorpay.enabled", () -> "true");
        registry.add("payment.razorpay.base-url", () -> "http://127.0.0.1:9");
        registry.add("payment.razorpay.key-id", () -> "rzp_test_failovertests");
        registry.add("payment.razorpay.key-secret", () -> "failover-test-key-secret");
        registry.add("payment.razorpay.webhook-secret", () -> TestPayments.RAZORPAY_WEBHOOK_SECRET);
        registry.add("payment.stripe.enabled", () -> "true");
        registry.add("payment.stripe.base-url", () -> "http://127.0.0.1:9");
        registry.add("payment.stripe.secret-key", () -> "sk_test_failovertests");
        registry.add("payment.stripe.publishable-key", () -> "pk_test_failovertests");
        registry.add("payment.stripe.webhook-secret", () -> TestPayments.STRIPE_WEBHOOK_SECRET);
    }

    @BeforeEach
    void setUp() {
        clock.moveTo(NOW);
        when(razorpay.name()).thenReturn(GatewayName.RAZORPAY);
        when(stripe.name()).thenReturn(GatewayName.STRIPE);
        when(razorpay.createOrder(any(), any())).thenAnswer(call -> new GatewayOrder("order_" + UUID.randomUUID()));
        when(stripe.createOrder(any(), any())).thenAnswer(call -> new GatewayOrder("pi_" + UUID.randomUUID()));
        when(razorpay.findOrder(any())).thenReturn(Optional.empty());
        when(stripe.findOrder(any())).thenReturn(Optional.empty());
    }

    @Test
    void whileRazorpayAnswersStripeIsNeverCalled() {
        PaymentDetails payment = started(paymentService.startPayment(newOrderPayment("149.50")));

        assertThat(payment.gateway()).isEqualTo(GatewayName.RAZORPAY);
        verify(stripe, never()).createOrder(any(), any());
        assertThat(startedOnStripe()).isZero();
    }

    @Test
    void whenRazorpayTimesOutTheNewPaymentGoesToStripe() {
        when(razorpay.createOrder(any(), any())).thenThrow(new GatewayUnavailableException("read timed out"));

        PaymentDetails payment = started(paymentService.startPayment(newOrderPayment("149.50")));

        assertThat(payment.gateway()).isEqualTo(GatewayName.STRIPE);
        assertThat(payment.gatewayOrderId()).startsWith("pi_");
        verify(stripe).createOrder(payment.id(), rupees("149.50"));
        verify(stripe, never()).findOrder(any());
        assertThat(startedOnStripe()).isEqualTo(1);
    }

    @Test
    void afterTwoFailuresRazorpayIsNotCalledForThirtySecondsThenOneTrialCallBringsItBack() {
        when(razorpay.createOrder(any(), any())).thenThrow(new GatewayUnavailableException("HTTP 503"))
                .thenThrow(new GatewayUnavailableException("HTTP 503"))
                .thenAnswer(call -> new GatewayOrder("order_" + UUID.randomUUID()));
        started(paymentService.startPayment(newOrderPayment("10")));
        started(paymentService.startPayment(newOrderPayment("20")));

        PaymentDetails whileOpen = started(paymentService.startPayment(newOrderPayment("30")));

        assertThat(whileOpen.gateway()).isEqualTo(GatewayName.STRIPE);
        verify(razorpay, times(2)).createOrder(any(), any());
        assertThat(circuitOpen(GatewayName.RAZORPAY)).isEqualTo(1);
        assertThat(circuitOpen(GatewayName.STRIPE)).isZero();

        clock.moveBy(Duration.ofSeconds(30));
        PaymentDetails afterTrial = started(paymentService.startPayment(newOrderPayment("40")));

        assertThat(afterTrial.gateway()).isEqualTo(GatewayName.RAZORPAY);
        assertThat(circuitOpen(GatewayName.RAZORPAY)).isZero();
        assertThat(startedOnStripe()).isEqualTo(3);
    }

    @Test
    void whenNoGatewayCanOpenTheOrderThePaymentWaitsAndARetryUsesTheOrderATimedOutCallOpened() {
        when(razorpay.createOrder(any(), any())).thenThrow(new GatewayUnavailableException("read timed out"));
        when(stripe.createOrder(any(), any())).thenThrow(new GatewayUnavailableException("read timed out"));
        StartPaymentCommand command = newOrderPayment("99");

        Result<PaymentDetails, StartPaymentFailure> down = paymentService.startPayment(command);
        PaymentDetails kept = paymentService.findByOrderId(command.orderId()).orElseThrow();
        when(razorpay.findOrder(kept.id())).thenReturn(Optional.of(new GatewayOrder("order_opened_in_time_out")));
        PaymentDetails retried = started(paymentService.startPayment(command));

        assertThat(down).isEqualTo(Result.failure(new StartPaymentFailure.GatewayUnavailable(kept.id())));
        assertThat(kept.gateway()).isNull();
        assertThat(retried.gateway()).isEqualTo(GatewayName.RAZORPAY);
        assertThat(retried.gatewayOrderId()).isEqualTo("order_opened_in_time_out");
        verify(razorpay, times(1)).createOrder(any(), any());
        verify(stripe, never()).findOrder(any());
    }

    @Test
    void aPaymentAtStripeStaysThereThroughADeclineAndRazorpayComingBackAndStripePaysIt() {
        when(razorpay.createOrder(any(), any())).thenThrow(new GatewayUnavailableException("read timed out"))
                .thenAnswer(call -> new GatewayOrder("order_" + UUID.randomUUID()));
        StartPaymentCommand command = newOrderPayment("50");
        PaymentDetails atStripe = started(paymentService.startPayment(command));

        GatewayEventOutcome declined = paymentService.recordGatewayEvent(GatewayName.STRIPE,
                new GatewayEvent.PaymentAttemptFailed(newEventId(), atStripe.gatewayOrderId(), "ch_declined",
                        "card_declined"));
        PaymentDetails startedAgain = started(paymentService.startPayment(command));
        GatewayEventOutcome paid = paymentService.recordGatewayEvent(GatewayName.STRIPE,
                new GatewayEvent.PaymentCaptured(newEventId(), atStripe.gatewayOrderId(), "ch_paid", rupees("50")));

        PaymentDetails payment = paymentService.findByOrderId(command.orderId()).orElseThrow();
        assertThat(declined).isEqualTo(GatewayEventOutcome.APPLIED);
        assertThat(startedAgain.gateway()).isEqualTo(GatewayName.STRIPE);
        assertThat(startedAgain.gatewayOrderId()).isEqualTo(atStripe.gatewayOrderId());
        assertThat(paid).isEqualTo(GatewayEventOutcome.APPLIED);
        assertThat(payment.status()).isEqualTo(PaymentStatus.PAID);
        assertThat(payment.gateway()).isEqualTo(GatewayName.STRIPE);
        assertThat(payment.failedAttempts()).isEqualTo(1);
        verify(razorpay, times(1)).createOrder(any(), any());
        verify(stripe, times(1)).createOrder(any(), any());
    }

    @Test
    void expiryAsksOnlyTheGatewayThatHoldsThePaymentAndLeavesItWhenThatGatewayIsDown() {
        when(razorpay.createOrder(any(), any())).thenThrow(new GatewayUnavailableException("read timed out"));
        PaymentDetails atStripe = started(paymentService.startPayment(newOrderPayment("75")));
        when(stripe.findCapturedPayment(anyString())).thenThrow(new GatewayUnavailableException("read timed out"));
        clock.moveBy(Duration.ofMinutes(10));

        DefaultPaymentService.ExpiryOutcome outcome = payments.expire(atStripe.id().value());

        assertThat(outcome).isEqualTo(DefaultPaymentService.ExpiryOutcome.GATEWAY_UNAVAILABLE);
        assertThat(paymentService.findByOrderId(atStripe.orderId()).orElseThrow().status())
                .isEqualTo(PaymentStatus.PENDING);
        verify(razorpay, never()).findCapturedPayment(anyString());
    }

    private double startedOnStripe() {
        Counter counter = meters.find("payment.payments.started_on_fallback").tag("gateway", "STRIPE").counter();
        return counter == null ? 0 : counter.count();
    }

    private double circuitOpen(GatewayName gateway) {
        return meters.get("payment.gateway.circuit_open").tag("gateway", gateway.name()).gauge().value();
    }
}
