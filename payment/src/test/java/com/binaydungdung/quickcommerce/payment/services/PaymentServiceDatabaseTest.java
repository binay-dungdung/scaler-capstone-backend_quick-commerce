package com.binaydungdung.quickcommerce.payment.services;

import com.binaydungdung.quickcommerce.payment.TestPayments;
import com.binaydungdung.quickcommerce.payment.api.CancelPaymentFailure;
import com.binaydungdung.quickcommerce.payment.api.GatewayEvent;
import com.binaydungdung.quickcommerce.payment.api.GatewayEventOutcome;
import com.binaydungdung.quickcommerce.payment.api.GatewayName;
import com.binaydungdung.quickcommerce.payment.api.PaymentCheckout;
import com.binaydungdung.quickcommerce.payment.api.PaymentDetails;
import com.binaydungdung.quickcommerce.payment.api.PaymentService;
import com.binaydungdung.quickcommerce.payment.api.PaymentStatus;
import com.binaydungdung.quickcommerce.payment.api.StartPaymentCommand;
import com.binaydungdung.quickcommerce.payment.api.StartPaymentFailure;
import com.binaydungdung.quickcommerce.payment.configs.PaymentConfiguration;
import com.binaydungdung.quickcommerce.payment.gateways.GatewayOrder;
import com.binaydungdung.quickcommerce.payment.gateways.GatewayUnavailableException;
import com.binaydungdung.quickcommerce.payment.gateways.PaymentGateway;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static com.binaydungdung.quickcommerce.payment.TestPayments.NOW;
import static com.binaydungdung.quickcommerce.payment.TestPayments.newOrderPayment;
import static com.binaydungdung.quickcommerce.payment.TestPayments.rupees;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The service on a real database, with the simulated gateway replaced by a mock that opens a new gateway order on
 * every call and has no order opened earlier. Every test pays for a new order.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({DefaultPaymentService.class, DefaultRefundService.class, PaymentConfiguration.class,
        RecordingPaymentListener.class})
class PaymentServiceDatabaseTest {

    @MockitoBean
    private PaymentGateway gateway;
    @Autowired
    private PaymentService paymentService;
    @Autowired
    private RecordingPaymentListener listener;
    @Autowired
    private MovableClock clock;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PlatformTransactionManager transactionManager;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        TestPayments.registerDatabase(registry);
    }

    @BeforeEach
    void setUp() {
        clock.moveTo(NOW);
        listener.failFromNowOn(false);
        when(gateway.name()).thenReturn(GatewayName.SIMULATED);
        when(gateway.createOrder(any(), any())).thenAnswer(call -> new GatewayOrder("order_" + UUID.randomUUID()));
        when(gateway.findOrder(any())).thenReturn(Optional.empty());
    }

    @Test
    void startingAPaymentOpensAnOrderAtTheGatewayForNewPaymentsAndStartingItAgainReturnsTheSamePayment() {
        StartPaymentCommand command = newOrderPayment("149.50");

        PaymentDetails first = started(paymentService.startPayment(command));
        PaymentDetails again = started(paymentService.startPayment(command));

        assertThat(first.status()).isEqualTo(PaymentStatus.PENDING);
        assertThat(first.amount()).isEqualTo(rupees("149.50"));
        assertThat(first.orderId()).isEqualTo(command.orderId());
        assertThat(first.accountId()).isEqualTo(command.accountId());
        assertThat(first.gateway()).isEqualTo(GatewayName.SIMULATED);
        assertThat(first.gatewayOrderId()).startsWith("order_");
        assertThat(first.expiresAt()).isEqualTo(NOW.plus(Duration.ofMinutes(10)));
        assertThat(again).isEqualTo(first);
        verify(gateway, times(1)).createOrder(any(), any());
        verify(gateway, never()).findOrder(any());
        assertThat(paymentService.findByOrderId(command.orderId())).contains(first);
    }

    @Test
    void aPaymentHasACheckoutForTheAppOnlyWhileItCanBePaid() {
        StartPaymentCommand command = newOrderPayment("149.50");
        StartPaymentCommand cancelled = newOrderPayment("20");
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);

        PaymentDetails notOpened = transaction.execute(status -> paymentService.createPayment(command));
        PaymentDetails opened = started(paymentService.startPayment(command));
        PaymentDetails cancelledPayment = started(paymentService.startPayment(cancelled));
        paymentService.cancelPayment(cancelled.orderId());
        clock.moveBy(Duration.ofMinutes(10));

        assertThat(notOpened.checkout()).isNull();
        assertThat(opened.checkout()).isEqualTo(new PaymentCheckout(GatewayName.SIMULATED, opened.gatewayOrderId(),
                null, null));
        assertThat(paymentService.findByOrderId(cancelled.orderId()).orElseThrow().checkout()).isNull();
        assertThat(cancelledPayment.checkout()).isNotNull();
        assertThat(paymentService.findByOrderId(command.orderId()).orElseThrow().checkout())
                .as("its time ran out, though the expiry job has not ended it yet")
                .isNull();
    }

    @Test
    void aPaymentCreatedInTheOrdersTransactionIsOpenedAtTheGatewayWithoutLookingForAnEarlierOrder() {
        StartPaymentCommand command = newOrderPayment("120");
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);

        PaymentDetails created = transaction.execute(status -> paymentService.createPayment(command));
        PaymentDetails createdAgain = transaction.execute(status -> paymentService.createPayment(command));
        PaymentDetails started = started(paymentService.startPayment(command));

        assertThat(created.status()).isEqualTo(PaymentStatus.PENDING);
        assertThat(created.gateway()).isNull();
        assertThat(created.gatewayOrderId()).isNull();
        assertThat(created.expiresAt()).isEqualTo(NOW.plus(Duration.ofMinutes(10)));
        assertThat(createdAgain).isEqualTo(created);
        assertThat(started.id()).isEqualTo(created.id());
        assertThat(started.gatewayOrderId()).startsWith("order_");
        verify(gateway, never()).findOrder(any());
        verify(gateway, times(1)).createOrder(created.id(), rupees("120"));
    }

    @Test
    void aPaymentIsCreatedOnlyInsideTheCallersTransactionAndGoesIfThatRollsBack() {
        StartPaymentCommand command = newOrderPayment("10");

        assertThatThrownBy(() -> paymentService.createPayment(command))
                .isInstanceOf(IllegalTransactionStateException.class);
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            paymentService.createPayment(command);
            status.setRollbackOnly();
        });

        assertThat(paymentService.findByOrderId(command.orderId())).isEmpty();
    }

    @Test
    void thePaymentsOfManyOrdersAreReadTogether() {
        PaymentDetails one = started(paymentService.startPayment(newOrderPayment("10")));
        PaymentDetails two = started(paymentService.startPayment(newOrderPayment("20")));

        assertThat(paymentService.findByOrderIds(List.of(one.orderId(), two.orderId(), UUID.randomUUID())))
                .containsExactlyInAnyOrder(one, two);
        assertThat(paymentService.findByOrderIds(List.of())).isEmpty();
    }

    @Test
    void whenTheGatewayIsDownThePaymentIsKeptAndStartingItAgainOpensTheGatewayOrder() {
        StartPaymentCommand command = newOrderPayment("99");
        when(gateway.createOrder(any(), any())).thenThrow(new GatewayUnavailableException("timed out"))
                .thenReturn(new GatewayOrder("order_after_retry_" + command.orderId()));

        Result<PaymentDetails, StartPaymentFailure> down = paymentService.startPayment(command);
        PaymentDetails kept = paymentService.findByOrderId(command.orderId()).orElseThrow();
        PaymentDetails retried = started(paymentService.startPayment(command));

        assertThat(down).isEqualTo(Result.failure(new StartPaymentFailure.GatewayUnavailable(kept.id())));
        assertThat(kept.gateway()).isNull();
        assertThat(kept.gatewayOrderId()).isNull();
        assertThat(retried.id()).isEqualTo(kept.id());
        assertThat(retried.gateway()).isEqualTo(GatewayName.SIMULATED);
        assertThat(retried.gatewayOrderId()).isEqualTo("order_after_retry_" + command.orderId());
        verify(gateway).findOrder(kept.id());
    }

    @Test
    void aRetryUsesTheOrderThatACallWhichTimedOutDidOpenInsteadOfOpeningAnother() {
        StartPaymentCommand command = newOrderPayment("99");
        when(gateway.createOrder(any(), any())).thenThrow(new GatewayUnavailableException("read timed out"));
        paymentService.startPayment(command);
        PaymentDetails kept = paymentService.findByOrderId(command.orderId()).orElseThrow();
        when(gateway.findOrder(kept.id())).thenReturn(Optional.of(new GatewayOrder("order_opened_in_time_out")));

        PaymentDetails retried = started(paymentService.startPayment(command));

        assertThat(retried.gatewayOrderId()).isEqualTo("order_opened_in_time_out");
        verify(gateway, times(1)).createOrder(any(), any());
    }

    @Test
    void whenTheGatewayCannotBeAskedForAnEarlierOrderTheRetryFailsAndOpensNothing() {
        StartPaymentCommand command = newOrderPayment("99");
        when(gateway.createOrder(any(), any())).thenThrow(new GatewayUnavailableException("timed out"));
        paymentService.startPayment(command);
        when(gateway.findOrder(any())).thenThrow(new GatewayUnavailableException("timed out"));

        Result<PaymentDetails, StartPaymentFailure> retried = paymentService.startPayment(command);

        assertThat(retried.isSuccess()).isFalse();
        assertThat(paymentService.findByOrderId(command.orderId()).orElseThrow().gatewayOrderId()).isNull();
        verify(gateway, times(1)).createOrder(any(), any());
    }

    @Test
    void twoStartsOfTheSameOrderAtTheSameMomentMakeOnePayment() throws Exception {
        StartPaymentCommand command = newOrderPayment("75");
        CountDownLatch start = new CountDownLatch(1);
        Callable<PaymentDetails> starting = () -> {
            start.await();
            return started(paymentService.startPayment(command));
        };
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<PaymentDetails> first = pool.submit(starting);
            Future<PaymentDetails> second = pool.submit(starting);
            start.countDown();

            PaymentDetails one = first.get(10, TimeUnit.SECONDS);
            PaymentDetails other = second.get(10, TimeUnit.SECONDS);

            assertThat(one.id()).isEqualTo(other.id());
            assertThat(one.gatewayOrderId()).isEqualTo(other.gatewayOrderId());
            assertThat(jdbc.queryForObject("SELECT count(*) FROM payment.payments WHERE order_id = ?",
                    Integer.class, command.orderId())).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void anOrderIsPaidForOneAmountByOneCustomer() {
        StartPaymentCommand command = newOrderPayment("75");
        started(paymentService.startPayment(command));

        assertThatThrownBy(() -> paymentService.startPayment(
                new StartPaymentCommand(command.orderId(), command.accountId(), rupees("76"))))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void startingAPaymentInsideATransactionIsRefused() {
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);

        assertThatThrownBy(() -> transaction.executeWithoutResult(
                status -> paymentService.startPayment(newOrderPayment("10"))))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test
    void aCaptureFromTheGatewayPaysThePaymentAndTellsTheListeners() {
        PaymentDetails payment = started(paymentService.startPayment(newOrderPayment("149.50")));
        clock.moveBy(Duration.ofMinutes(2));

        GatewayEventOutcome outcome = record(captured(payment, "149.50"));

        PaymentDetails paid = paymentService.findByOrderId(payment.orderId()).orElseThrow();
        assertThat(outcome).isEqualTo(GatewayEventOutcome.APPLIED);
        assertThat(paid.status()).isEqualTo(PaymentStatus.PAID);
        assertThat(paid.gatewayPaymentId()).isEqualTo("pay_" + payment.id().value());
        assertThat(paid.paidAt()).isEqualTo(NOW.plus(Duration.ofMinutes(2)));
        assertThat(paid.paidAfterEnd()).isFalse();
        assertThat(listener.heardAbout(payment.orderId())).containsExactly("PAID " + payment.orderId());
    }

    @Test
    void theSameEventSentTwiceIsAppliedOnce() {
        PaymentDetails payment = started(paymentService.startPayment(newOrderPayment("50")));
        GatewayEvent event = captured(payment, "50");

        assertThat(record(event)).isEqualTo(GatewayEventOutcome.APPLIED);
        assertThat(record(event)).isEqualTo(GatewayEventOutcome.DUPLICATE);

        assertThat(listener.heardAbout(payment.orderId())).hasSize(1);
    }

    @Test
    void aFailedAttemptKeepsThePaymentPendingSoTheCustomerCanTryAgain() {
        PaymentDetails payment = started(paymentService.startPayment(newOrderPayment("50")));

        GatewayEventOutcome outcome = record(new GatewayEvent.PaymentAttemptFailed(
                newEventId(), payment.gatewayOrderId(), "pay_declined", "Card declined by the bank"));

        PaymentDetails after = paymentService.findByOrderId(payment.orderId()).orElseThrow();
        assertThat(outcome).isEqualTo(GatewayEventOutcome.APPLIED);
        assertThat(after.status()).isEqualTo(PaymentStatus.PENDING);
        assertThat(after.failedAttempts()).isEqualTo(1);
        assertThat(after.lastFailureReason()).isEqualTo("Card declined by the bank");
        assertThat(record(captured(payment, "50"))).isEqualTo(GatewayEventOutcome.APPLIED);
    }

    @Test
    void aCaptureOfAnotherAmountIsNotTakenAsPayment() {
        PaymentDetails payment = started(paymentService.startPayment(newOrderPayment("50")));

        GatewayEventOutcome outcome = record(captured(payment, "5"));

        assertThat(outcome).isEqualTo(GatewayEventOutcome.IGNORED);
        assertThat(paymentService.findByOrderId(payment.orderId()).orElseThrow().status())
                .isEqualTo(PaymentStatus.PENDING);
        assertThat(listener.heardAbout(payment.orderId())).isEmpty();
    }

    @Test
    void aCaptureAfterTheOrderWasCancelledIsKeptSoTheMoneyCanGoBack() {
        PaymentDetails payment = started(paymentService.startPayment(newOrderPayment("50")));
        paymentService.cancelPayment(payment.orderId());

        GatewayEventOutcome outcome = record(captured(payment, "50"));

        PaymentDetails after = paymentService.findByOrderId(payment.orderId()).orElseThrow();
        assertThat(outcome).isEqualTo(GatewayEventOutcome.APPLIED);
        assertThat(after.status()).isEqualTo(PaymentStatus.CANCELLED);
        assertThat(after.paidAfterEnd()).isTrue();
        assertThat(after.gatewayPaymentId()).isEqualTo("pay_" + payment.id().value());
        assertThat(listener.heardAbout(payment.orderId())).isEmpty();
    }

    @Test
    void anEventFromAnotherGatewayIsNotTakenForThisGatewaysOrderOrEvent() {
        PaymentDetails payment = started(paymentService.startPayment(newOrderPayment("50")));
        GatewayEvent event = captured(payment, "50");

        assertThat(paymentService.recordGatewayEvent(GatewayName.RAZORPAY, event))
                .isEqualTo(GatewayEventOutcome.IGNORED);
        assertThat(paymentService.findByOrderId(payment.orderId()).orElseThrow().status())
                .isEqualTo(PaymentStatus.PENDING);
        assertThat(paymentService.recordGatewayEvent(GatewayName.SIMULATED, event))
                .isEqualTo(GatewayEventOutcome.APPLIED);
    }

    @Test
    void anEventForAGatewayOrderNoPaymentHasIsIgnored() {
        GatewayEventOutcome outcome = record(
                new GatewayEvent.PaymentCaptured(newEventId(), "order_nobody_knows", "pay_1", rupees("10")));

        assertThat(outcome).isEqualTo(GatewayEventOutcome.IGNORED);
    }

    @Test
    void aPendingPaymentCanBeCancelledOnceAndAPaidOneCannot() {
        PaymentDetails pending = started(paymentService.startPayment(newOrderPayment("50")));
        PaymentDetails paid = started(paymentService.startPayment(newOrderPayment("60")));
        record(captured(paid, "60"));
        UUID unknownOrder = UUID.randomUUID();

        PaymentDetails cancelled = success(paymentService.cancelPayment(pending.orderId()));
        PaymentDetails again = success(paymentService.cancelPayment(pending.orderId()));

        assertThat(cancelled.status()).isEqualTo(PaymentStatus.CANCELLED);
        assertThat(again).isEqualTo(cancelled);
        assertThat(paymentService.cancelPayment(paid.orderId()))
                .isEqualTo(Result.failure(new CancelPaymentFailure.AlreadyPaid(paid.id())));
        assertThat(paymentService.cancelPayment(unknownOrder))
                .isEqualTo(Result.failure(new CancelPaymentFailure.PaymentNotFound(unknownOrder)));
    }

    @Test
    void whenAListenerFailsThePaymentStaysPendingAndTheGatewayCanSendTheEventAgain() {
        PaymentDetails payment = started(paymentService.startPayment(newOrderPayment("50")));
        GatewayEvent event = captured(payment, "50");
        listener.failFromNowOn(true);

        assertThatThrownBy(() -> record(event)).hasMessage("listener failed");

        assertThat(paymentService.findByOrderId(payment.orderId()).orElseThrow().status())
                .isEqualTo(PaymentStatus.PENDING);
        listener.failFromNowOn(false);
        assertThat(record(event)).isEqualTo(GatewayEventOutcome.APPLIED);
        assertThat(listener.heardAbout(payment.orderId())).containsExactly("PAID " + payment.orderId());
    }

    /** An event from the simulated gateway, which is the gateway for new payments here. */
    private GatewayEventOutcome record(GatewayEvent event) {
        return paymentService.recordGatewayEvent(GatewayName.SIMULATED, event);
    }

    static GatewayEvent captured(PaymentDetails payment, String amount) {
        return new GatewayEvent.PaymentCaptured(newEventId(), payment.gatewayOrderId(), "pay_" + payment.id().value(),
                rupees(amount));
    }

    static String newEventId() {
        return "evt_" + UUID.randomUUID();
    }

    static PaymentDetails started(Result<PaymentDetails, StartPaymentFailure> result) {
        return success(result);
    }

    static <S, F> S success(Result<S, F> result) {
        assertThat(result.isSuccess()).as("expected success but was %s", result).isTrue();
        return ((Result.Success<S, F>) result).value();
    }

}