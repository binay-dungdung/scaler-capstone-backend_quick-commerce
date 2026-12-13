package com.binaydungdung.quickcommerce.payment.services;

import com.binaydungdung.quickcommerce.payment.TestPayments;
import com.binaydungdung.quickcommerce.payment.api.GatewayName;
import com.binaydungdung.quickcommerce.payment.api.PaymentDetails;
import com.binaydungdung.quickcommerce.payment.api.PaymentService;
import com.binaydungdung.quickcommerce.payment.api.PaymentStatus;
import com.binaydungdung.quickcommerce.payment.api.StartPaymentCommand;
import com.binaydungdung.quickcommerce.payment.configs.PaymentConfiguration;
import com.binaydungdung.quickcommerce.payment.gateways.CapturedPayment;
import com.binaydungdung.quickcommerce.payment.gateways.GatewayOrder;
import com.binaydungdung.quickcommerce.payment.gateways.GatewayUnavailableException;
import com.binaydungdung.quickcommerce.payment.gateways.PaymentGateway;
import com.binaydungdung.quickcommerce.shared.testing.MovableClock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

import static com.binaydungdung.quickcommerce.payment.TestPayments.NOW;
import static com.binaydungdung.quickcommerce.payment.TestPayments.newOrderPayment;
import static com.binaydungdung.quickcommerce.payment.TestPayments.rupees;
import static com.binaydungdung.quickcommerce.payment.services.PaymentServiceDatabaseTest.started;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Batches of 2, so that a run has to go round more than once and has to page past payments it leaves pending. Every
 * test starts with no pending payments, and the gateway mock reports nothing paid unless a test says so.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({DefaultPaymentService.class, DefaultRefundService.class, PaymentConfiguration.class,
        RecordingPaymentListener.class})
@TestPropertySource(properties = "payment.expiry.batch-size=2")
class PaymentExpiryTest {

    @MockitoBean
    private PaymentGateway gateway;
    @Autowired
    private PaymentService paymentService;
    @Autowired
    private PaymentExpiry expiry;
    @Autowired
    private RecordingPaymentListener listener;
    @Autowired
    private MovableClock clock;
    @Autowired
    private JdbcTemplate jdbc;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        TestPayments.registerDatabase(registry);
    }

    @BeforeEach
    void setUp() {
        clock.moveTo(NOW);
        listener.failFromNowOn(false);
        jdbc.update("DELETE FROM payment.refunds");
        jdbc.update("DELETE FROM payment.payments");
        when(gateway.name()).thenReturn(GatewayName.SIMULATED);
        when(gateway.createOrder(any(), any())).thenAnswer(call -> new GatewayOrder("order_" + UUID.randomUUID()));
        when(gateway.findOrder(any())).thenReturn(Optional.empty());
        when(gateway.findCapturedPayment(anyString())).thenReturn(Optional.empty());
    }

    @Test
    void paymentsNobodyPaidInTimeExpireAndTheListenersHear() {
        PaymentDetails first = start("10");
        PaymentDetails second = start("20");
        PaymentDetails third = start("30");
        clock.moveBy(Duration.ofMinutes(5));
        PaymentDetails recent = start("40");
        clock.moveBy(Duration.ofMinutes(5));

        PaymentExpiry.Run run = expiry.expireRunOut();

        assertThat(run).isEqualTo(new PaymentExpiry.Run(3, 0, 0));
        assertThat(status(first)).isEqualTo(PaymentStatus.EXPIRED);
        assertThat(status(third)).isEqualTo(PaymentStatus.EXPIRED);
        assertThat(status(recent)).isEqualTo(PaymentStatus.PENDING);
        assertThat(listener.heardAbout(second.orderId())).containsExactly("EXPIRED " + second.orderId());
        assertThat(expiry.expireRunOut()).isEqualTo(new PaymentExpiry.Run(0, 0, 0));
    }

    @Test
    void aPaymentTheCustomerPaidWhoseWebhookNeverCameBecomesPaid() {
        PaymentDetails payment = start("149.50");
        when(gateway.findCapturedPayment(payment.gatewayOrderId()))
                .thenReturn(Optional.of(new CapturedPayment("pay_lost_webhook", rupees("149.50"))));
        clock.moveBy(Duration.ofMinutes(10));

        PaymentExpiry.Run run = expiry.expireRunOut();

        PaymentDetails paid = paymentService.findByOrderId(payment.orderId()).orElseThrow();
        assertThat(run).isEqualTo(new PaymentExpiry.Run(0, 1, 0));
        assertThat(paid.status()).isEqualTo(PaymentStatus.PAID);
        assertThat(paid.gatewayPaymentId()).isEqualTo("pay_lost_webhook");
        assertThat(listener.heardAbout(payment.orderId())).containsExactly("PAID " + payment.orderId());
    }

    @Test
    void whenTheGatewayIsDownThePaymentIsLeftAndALaterRunFinishesTheWork() {
        PaymentDetails payment = start("10");
        when(gateway.findCapturedPayment(payment.gatewayOrderId()))
                .thenThrow(new GatewayUnavailableException("timed out"))
                .thenReturn(Optional.empty());
        clock.moveBy(Duration.ofMinutes(10));

        assertThat(expiry.expireRunOut()).isEqualTo(new PaymentExpiry.Run(0, 0, 1));
        assertThat(status(payment)).isEqualTo(PaymentStatus.PENDING);

        assertThat(expiry.expireRunOut()).isEqualTo(new PaymentExpiry.Run(1, 0, 0));
        assertThat(status(payment)).isEqualTo(PaymentStatus.EXPIRED);
    }

    @Test
    void aPaymentAtAGatewayThatIsNoLongerTurnedOnIsLeftPendingForSomeoneToLookAt() {
        PaymentDetails payment = start("10");
        jdbc.update("UPDATE payment.payments SET gateway = 'RAZORPAY' WHERE id = ?", payment.id().value());
        clock.moveBy(Duration.ofMinutes(10));

        assertThat(expiry.expireRunOut()).isEqualTo(new PaymentExpiry.Run(0, 0, 1));

        assertThat(status(payment)).isEqualTo(PaymentStatus.PENDING);
        verify(gateway, never()).findCapturedPayment(anyString());
    }

    @Test
    void paymentsAtAGatewayThatCannotBeAskedDoNotHoldUpPaymentsAtOneThatCan() {
        PaymentDetails first = start("10");
        PaymentDetails second = start("20");
        PaymentDetails third = start("30");
        clock.moveBy(Duration.ofSeconds(1));
        PaymentDetails atSimulated = start("40");
        jdbc.update("UPDATE payment.payments SET gateway = 'RAZORPAY' WHERE id IN (?, ?, ?)", first.id().value(),
                second.id().value(), third.id().value());
        clock.moveBy(Duration.ofMinutes(10));

        PaymentExpiry.Run run = expiry.expireRunOut();

        assertThat(run).isEqualTo(new PaymentExpiry.Run(1, 0, 3));
        assertThat(status(atSimulated)).isEqualTo(PaymentStatus.EXPIRED);
        assertThat(status(first)).isEqualTo(PaymentStatus.PENDING);
        assertThat(status(third)).isEqualTo(PaymentStatus.PENDING);
    }

    @Test
    void aPaymentThatNeverGotAGatewayOrderExpiresWithoutAskingTheGateway() {
        when(gateway.createOrder(any(), any())).thenThrow(new GatewayUnavailableException("timed out"));
        StartPaymentCommand command = newOrderPayment("10");
        paymentService.startPayment(command);
        clock.moveBy(Duration.ofMinutes(10));

        assertThat(expiry.expireRunOut()).isEqualTo(new PaymentExpiry.Run(1, 0, 0));

        assertThat(paymentService.findByOrderId(command.orderId()).orElseThrow().status())
                .isEqualTo(PaymentStatus.EXPIRED);
        verify(gateway, never()).findCapturedPayment(anyString());
    }

    private PaymentDetails start(String amount) {
        return started(paymentService.startPayment(newOrderPayment(amount)));
    }

    private PaymentStatus status(PaymentDetails payment) {
        return paymentService.findByOrderId(payment.orderId()).orElseThrow().status();
    }
}