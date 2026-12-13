package com.binaydungdung.quickcommerce.payment.services;

import com.binaydungdung.quickcommerce.payment.TestPayments;
import com.binaydungdung.quickcommerce.payment.api.GatewayEvent;
import com.binaydungdung.quickcommerce.payment.api.GatewayName;
import com.binaydungdung.quickcommerce.payment.api.PaymentDetails;
import com.binaydungdung.quickcommerce.payment.api.PaymentService;
import com.binaydungdung.quickcommerce.payment.api.StartPaymentCommand;
import com.binaydungdung.quickcommerce.payment.configs.PaymentConfiguration;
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

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static com.binaydungdung.quickcommerce.payment.TestPayments.NOW;
import static com.binaydungdung.quickcommerce.payment.TestPayments.newOrderPayment;
import static com.binaydungdung.quickcommerce.payment.services.PaymentServiceDatabaseTest.newEventId;
import static com.binaydungdung.quickcommerce.payment.services.PaymentServiceDatabaseTest.started;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Batches of 2, so that a run has to go round more than once and has to page past gateway orders it leaves open. Every
 * test starts with no payments, and the gateway mock closes every order unless a test says otherwise.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({DefaultPaymentService.class, DefaultRefundService.class, PaymentConfiguration.class,
        RecordingPaymentListener.class})
@TestPropertySource(properties = "payment.gateway-order-closing.batch-size=2")
class GatewayOrderCloserTest {

    @MockitoBean
    private PaymentGateway gateway;
    @Autowired
    private PaymentService paymentService;
    @Autowired
    private PaymentExpiry expiry;
    @Autowired
    private GatewayOrderCloser closer;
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
    void expiredAndCancelledPaymentsHaveTheirGatewayOrdersClosedOnce() {
        PaymentDetails expired = start("10");
        PaymentDetails cancelled = start("20");
        PaymentDetails alsoCancelled = start("30");
        PaymentDetails paid = start("40");
        paymentService.cancelPayment(cancelled.orderId());
        paymentService.cancelPayment(alsoCancelled.orderId());
        pay(paid);
        clock.moveBy(Duration.ofMinutes(10));
        expiry.expireRunOut();
        PaymentDetails pending = start("50");

        GatewayOrderCloser.Run run = closer.closeEnded();

        assertThat(run).isEqualTo(new GatewayOrderCloser.Run(3, 0));
        verify(gateway).closeOrder(expired.gatewayOrderId());
        verify(gateway).closeOrder(cancelled.gatewayOrderId());
        verify(gateway).closeOrder(alsoCancelled.gatewayOrderId());
        verify(gateway, never()).closeOrder(paid.gatewayOrderId());
        verify(gateway, never()).closeOrder(pending.gatewayOrderId());
        assertThat(closedAt(cancelled)).isEqualTo(clock.instant());
        assertThat(closedAt(paid)).isNull();
        assertThat(closer.closeEnded()).isEqualTo(new GatewayOrderCloser.Run(0, 0));
    }

    @Test
    void aGatewayOrderThatCannotBeClosedNowIsTriedAgainByTheNextRun() {
        PaymentDetails payment = start("10");
        PaymentDetails other = start("20");
        paymentService.cancelPayment(payment.orderId());
        paymentService.cancelPayment(other.orderId());
        doThrow(new GatewayUnavailableException("timed out")).doNothing()
                .when(gateway).closeOrder(payment.gatewayOrderId());

        assertThat(closer.closeEnded()).isEqualTo(new GatewayOrderCloser.Run(1, 1));
        assertThat(closedAt(payment)).isNull();
        assertThat(closedAt(other)).isNotNull();

        assertThat(closer.closeEnded()).isEqualTo(new GatewayOrderCloser.Run(1, 0));
        assertThat(closedAt(payment)).isNotNull();
        verify(gateway, times(2)).closeOrder(payment.gatewayOrderId());
    }

    @Test
    void aGatewayOrderIsLeftOnceStopAfterHasPassedSinceItsPaymentEnded() {
        PaymentDetails payment = start("10");
        paymentService.cancelPayment(payment.orderId());
        doThrow(new GatewayUnavailableException("timed out")).when(gateway).closeOrder(payment.gatewayOrderId());
        assertThat(closer.closeEnded()).isEqualTo(new GatewayOrderCloser.Run(0, 1));

        clock.moveBy(Duration.ofHours(24));

        assertThat(closer.closeEnded()).isEqualTo(new GatewayOrderCloser.Run(0, 0));
        verify(gateway, times(1)).closeOrder(payment.gatewayOrderId());
    }

    @Test
    void aPaymentTheGatewayCapturedAfterItEndedHasNothingLeftToClose() {
        PaymentDetails payment = start("10");
        paymentService.cancelPayment(payment.orderId());
        pay(payment);

        assertThat(closer.closeEnded()).isEqualTo(new GatewayOrderCloser.Run(0, 0));
        verify(gateway, never()).closeOrder(anyString());
    }

    @Test
    void aPaymentThatNeverGotAGatewayOrderHasNothingToClose() {
        StartPaymentCommand command = newOrderPayment("10");
        when(gateway.createOrder(any(), any())).thenThrow(new GatewayUnavailableException("timed out"));
        paymentService.startPayment(command);
        paymentService.cancelPayment(command.orderId());

        assertThat(closer.closeEnded()).isEqualTo(new GatewayOrderCloser.Run(0, 0));
        verify(gateway, never()).closeOrder(anyString());
    }

    @Test
    void aGatewayOrderAtAGatewayThatIsNoLongerTurnedOnStaysOpen() {
        PaymentDetails payment = start("10");
        paymentService.cancelPayment(payment.orderId());
        jdbc.update("UPDATE payment.payments SET gateway = 'RAZORPAY' WHERE id = ?", payment.id().value());

        assertThat(closer.closeEnded()).isEqualTo(new GatewayOrderCloser.Run(0, 1));
        assertThat(closedAt(payment)).isNull();
        verify(gateway, never()).closeOrder(anyString());
    }

    private PaymentDetails start(String amount) {
        return started(paymentService.startPayment(newOrderPayment(amount)));
    }

    private void pay(PaymentDetails payment) {
        paymentService.recordGatewayEvent(GatewayName.SIMULATED, new GatewayEvent.PaymentCaptured(newEventId(),
                payment.gatewayOrderId(), "pay_" + payment.id().value(), payment.amount()));
    }

    private Instant closedAt(PaymentDetails payment) {
        Timestamp closedAt = jdbc.queryForObject("SELECT gateway_order_closed_at FROM payment.payments WHERE id = ?",
                Timestamp.class, payment.id().value());
        return closedAt == null ? null : closedAt.toInstant();
    }
}
