package com.binaydungdung.quickcommerce.payment.service;

import com.binaydungdung.quickcommerce.payment.MovableClock;
import com.binaydungdung.quickcommerce.payment.TestPayments;
import com.binaydungdung.quickcommerce.payment.TestPostgres;
import com.binaydungdung.quickcommerce.payment.api.GatewayEvent;
import com.binaydungdung.quickcommerce.payment.api.GatewayEventOutcome;
import com.binaydungdung.quickcommerce.payment.api.GatewayName;
import com.binaydungdung.quickcommerce.payment.api.PaymentCheckout;
import com.binaydungdung.quickcommerce.payment.api.PaymentDetails;
import com.binaydungdung.quickcommerce.payment.api.PaymentService;
import com.binaydungdung.quickcommerce.payment.api.PaymentStatus;
import com.binaydungdung.quickcommerce.payment.api.StartPaymentCommand;
import com.binaydungdung.quickcommerce.payment.api.StartPaymentFailure;
import com.binaydungdung.quickcommerce.payment.config.PaymentConfiguration;
import com.binaydungdung.quickcommerce.payment.gateway.GatewayOrder;
import com.binaydungdung.quickcommerce.payment.gateway.GatewayUnavailableException;
import com.binaydungdung.quickcommerce.payment.gateway.stripe.StripePaymentGateway;
import com.binaydungdung.quickcommerce.shareddomain.outcome.Result;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

import static com.binaydungdung.quickcommerce.payment.TestPayments.NOW;
import static com.binaydungdung.quickcommerce.payment.TestPayments.newOrderPayment;
import static com.binaydungdung.quickcommerce.payment.TestPayments.rupees;
import static com.binaydungdung.quickcommerce.payment.service.PaymentServiceDatabaseTest.newEventId;
import static com.binaydungdung.quickcommerce.payment.service.PaymentServiceDatabaseTest.started;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The service on a real database with Stripe as the gateway for new payments, played by a mock in place of the real
 * client. The simulated gateway is turned on too, as it would be on a laptop.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({DefaultPaymentService.class, DefaultRefundService.class, PaymentConfiguration.class,
        RecordingPaymentListener.class})
class StripePaymentServiceDatabaseTest {

    @MockitoBean
    private StripePaymentGateway stripe;
    @Autowired
    private PaymentService paymentService;
    @Autowired
    private RecordingPaymentListener listener;
    @Autowired
    private MovableClock clock;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        TestPostgres.register(registry);
        registry.add("payment.new-payments-gateway", () -> "STRIPE");
        registry.add("payment.stripe.enabled", () -> "true");
        registry.add("payment.stripe.base-url", () -> "http://127.0.0.1:9");
        registry.add("payment.stripe.secret-key", () -> "sk_test_databasetests");
        registry.add("payment.stripe.publishable-key", () -> "pk_test_databasetests");
        registry.add("payment.stripe.webhook-secret", () -> TestPayments.STRIPE_WEBHOOK_SECRET);
    }

    @BeforeEach
    void setUp() {
        clock.moveTo(NOW);
        listener.failFromNowOn(false);
        when(stripe.name()).thenReturn(GatewayName.STRIPE);
        when(stripe.findOrder(any())).thenReturn(Optional.empty());
    }

    @Test
    void aNewPaymentIsHeldByStripeAndStripesSuccessEventPaysIt() {
        StartPaymentCommand command = newOrderPayment("149.50");
        when(stripe.createOrder(any(), any())).thenReturn(new GatewayOrder("pi_" + command.orderId()));

        PaymentDetails payment = started(paymentService.startPayment(command));
        GatewayEventOutcome outcome = paymentService.recordGatewayEvent(GatewayName.STRIPE,
                new GatewayEvent.PaymentCaptured(newEventId(), payment.gatewayOrderId(), "ch_" + command.orderId(),
                        rupees("149.50")));

        PaymentDetails paid = paymentService.findByOrderId(command.orderId()).orElseThrow();
        assertThat(payment.gateway()).isEqualTo(GatewayName.STRIPE);
        assertThat(payment.gatewayOrderId()).isEqualTo("pi_" + command.orderId());
        assertThat(outcome).isEqualTo(GatewayEventOutcome.APPLIED);
        assertThat(paid.status()).isEqualTo(PaymentStatus.PAID);
        assertThat(paid.gatewayPaymentId()).isEqualTo("ch_" + command.orderId());
        assertThat(listener.heardAbout(command.orderId())).containsExactly("PAID " + command.orderId());
    }

    @Test
    void theAppGetsThePublishableKeyAndTheClientSecretToPayThePaymentIntentUntilItIsPaid() {
        StartPaymentCommand command = newOrderPayment("149.50");
        String clientSecret = "pi_" + command.orderId() + "_secret_YrKJUKribcBjcG8HVhfZluoGH";
        when(stripe.createOrder(any(), any())).thenReturn(new GatewayOrder("pi_" + command.orderId(), clientSecret));

        PaymentDetails payment = started(paymentService.startPayment(command));
        PaymentDetails readAgain = paymentService.findByOrderId(command.orderId()).orElseThrow();
        paymentService.recordGatewayEvent(GatewayName.STRIPE, new GatewayEvent.PaymentCaptured(newEventId(),
                payment.gatewayOrderId(), "ch_" + command.orderId(), rupees("149.50")));

        assertThat(payment.checkout()).isEqualTo(new PaymentCheckout(GatewayName.STRIPE, "pi_" + command.orderId(),
                "pk_test_databasetests", clientSecret));
        assertThat(readAgain.checkout()).isEqualTo(payment.checkout());
        assertThat(payment.toString()).doesNotContain(clientSecret);
        assertThat(paymentService.findByOrderId(command.orderId()).orElseThrow().checkout()).isNull();
    }

    @Test
    void aRetryAfterATimeoutCreatesThePaymentIntentAgainForTheSamePaymentSoStripeReturnsTheFirstOne() {
        StartPaymentCommand command = newOrderPayment("99");
        when(stripe.createOrder(any(), any())).thenThrow(new GatewayUnavailableException("read timed out"))
                .thenReturn(new GatewayOrder("pi_" + command.orderId()));

        Result<PaymentDetails, StartPaymentFailure> down = paymentService.startPayment(command);
        PaymentDetails retried = started(paymentService.startPayment(command));

        assertThat(down.isSuccess()).isFalse();
        assertThat(retried.gateway()).isEqualTo(GatewayName.STRIPE);
        assertThat(retried.gatewayOrderId()).isEqualTo("pi_" + command.orderId());
        verify(stripe, times(2)).createOrder(retried.id(), rupees("99"));
    }

    @Test
    void anEventSentToStripesWebhookCannotPayAnotherGatewaysOrderWithTheSameId() {
        StartPaymentCommand command = newOrderPayment("50");
        when(stripe.createOrder(any(), any())).thenReturn(new GatewayOrder("pi_" + command.orderId()));
        PaymentDetails payment = started(paymentService.startPayment(command));
        GatewayEvent event = new GatewayEvent.PaymentCaptured(newEventId(), payment.gatewayOrderId(), "ch_1",
                rupees("50"));

        assertThat(paymentService.recordGatewayEvent(GatewayName.RAZORPAY, event))
                .isEqualTo(GatewayEventOutcome.IGNORED);
        assertThat(paymentService.findByOrderId(command.orderId()).orElseThrow().status())
                .isEqualTo(PaymentStatus.PENDING);
    }
}
