package com.binaydungdung.quickcommerce.payment.service;

import com.binaydungdung.quickcommerce.payment.MovableClock;
import com.binaydungdung.quickcommerce.payment.TestPostgres;
import com.binaydungdung.quickcommerce.payment.api.CancelPaymentFailure;
import com.binaydungdung.quickcommerce.payment.api.GatewayEvent;
import com.binaydungdung.quickcommerce.payment.api.GatewayEventOutcome;
import com.binaydungdung.quickcommerce.payment.api.PaymentDetails;
import com.binaydungdung.quickcommerce.payment.api.PaymentService;
import com.binaydungdung.quickcommerce.payment.api.PaymentStatus;
import com.binaydungdung.quickcommerce.payment.api.StartPaymentCommand;
import com.binaydungdung.quickcommerce.payment.api.StartPaymentFailure;
import com.binaydungdung.quickcommerce.payment.config.PaymentConfiguration;
import com.binaydungdung.quickcommerce.payment.gateway.GatewayOrder;
import com.binaydungdung.quickcommerce.payment.gateway.GatewayUnavailableException;
import com.binaydungdung.quickcommerce.payment.gateway.PaymentGateway;
import com.binaydungdung.quickcommerce.shareddomain.outcome.Result;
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
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The service on a real database, with the gateway replaced by a mock that opens a new gateway order on every call.
 * Every test pays for a new order.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({DefaultPaymentService.class, PaymentConfiguration.class, RecordingPaymentListener.class})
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
        TestPostgres.register(registry);
    }

    @BeforeEach
    void setUp() {
        clock.moveTo(NOW);
        listener.failFromNowOn(false);
        when(gateway.createOrder(any(), any())).thenAnswer(call -> new GatewayOrder("order_" + UUID.randomUUID()));
    }

    @Test
    void startingAPaymentOpensAGatewayOrderAndStartingItAgainReturnsTheSamePayment() {
        StartPaymentCommand command = newOrderPayment("149.50");

        PaymentDetails first = started(paymentService.startPayment(command));
        PaymentDetails again = started(paymentService.startPayment(command));

        assertThat(first.status()).isEqualTo(PaymentStatus.PENDING);
        assertThat(first.amount()).isEqualTo(rupees("149.50"));
        assertThat(first.orderId()).isEqualTo(command.orderId());
        assertThat(first.accountId()).isEqualTo(command.accountId());
        assertThat(first.gatewayOrderId()).startsWith("order_");
        assertThat(first.expiresAt()).isEqualTo(NOW.plus(Duration.ofMinutes(10)));
        assertThat(again).isEqualTo(first);
        verify(gateway, times(1)).createOrder(any(), any());
        assertThat(paymentService.findByOrderId(command.orderId())).contains(first);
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
        assertThat(kept.gatewayOrderId()).isNull();
        assertThat(retried.id()).isEqualTo(kept.id());
        assertThat(retried.gatewayOrderId()).isEqualTo("order_after_retry_" + command.orderId());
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

        GatewayEventOutcome outcome = paymentService.recordGatewayEvent(captured(payment, "149.50"));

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

        assertThat(paymentService.recordGatewayEvent(event)).isEqualTo(GatewayEventOutcome.APPLIED);
        assertThat(paymentService.recordGatewayEvent(event)).isEqualTo(GatewayEventOutcome.DUPLICATE);

        assertThat(listener.heardAbout(payment.orderId())).hasSize(1);
    }

    @Test
    void aFailedAttemptKeepsThePaymentPendingSoTheCustomerCanTryAgain() {
        PaymentDetails payment = started(paymentService.startPayment(newOrderPayment("50")));

        GatewayEventOutcome outcome = paymentService.recordGatewayEvent(new GatewayEvent.PaymentAttemptFailed(
                newEventId(), payment.gatewayOrderId(), "pay_declined", "Card declined by the bank"));

        PaymentDetails after = paymentService.findByOrderId(payment.orderId()).orElseThrow();
        assertThat(outcome).isEqualTo(GatewayEventOutcome.APPLIED);
        assertThat(after.status()).isEqualTo(PaymentStatus.PENDING);
        assertThat(after.failedAttempts()).isEqualTo(1);
        assertThat(after.lastFailureReason()).isEqualTo("Card declined by the bank");
        assertThat(paymentService.recordGatewayEvent(captured(payment, "50"))).isEqualTo(GatewayEventOutcome.APPLIED);
    }

    @Test
    void aCaptureOfAnotherAmountIsNotTakenAsPayment() {
        PaymentDetails payment = started(paymentService.startPayment(newOrderPayment("50")));

        GatewayEventOutcome outcome = paymentService.recordGatewayEvent(captured(payment, "5"));

        assertThat(outcome).isEqualTo(GatewayEventOutcome.IGNORED);
        assertThat(paymentService.findByOrderId(payment.orderId()).orElseThrow().status())
                .isEqualTo(PaymentStatus.PENDING);
        assertThat(listener.heardAbout(payment.orderId())).isEmpty();
    }

    @Test
    void aCaptureAfterTheOrderWasCancelledIsKeptSoTheMoneyCanGoBack() {
        PaymentDetails payment = started(paymentService.startPayment(newOrderPayment("50")));
        paymentService.cancelPayment(payment.orderId());

        GatewayEventOutcome outcome = paymentService.recordGatewayEvent(captured(payment, "50"));

        PaymentDetails after = paymentService.findByOrderId(payment.orderId()).orElseThrow();
        assertThat(outcome).isEqualTo(GatewayEventOutcome.APPLIED);
        assertThat(after.status()).isEqualTo(PaymentStatus.CANCELLED);
        assertThat(after.paidAfterEnd()).isTrue();
        assertThat(after.gatewayPaymentId()).isEqualTo("pay_" + payment.id().value());
        assertThat(listener.heardAbout(payment.orderId())).isEmpty();
    }

    @Test
    void anEventForAGatewayOrderNoPaymentHasIsIgnored() {
        GatewayEventOutcome outcome = paymentService.recordGatewayEvent(
                new GatewayEvent.PaymentCaptured(newEventId(), "order_nobody_knows", "pay_1", rupees("10")));

        assertThat(outcome).isEqualTo(GatewayEventOutcome.IGNORED);
    }

    @Test
    void aPendingPaymentCanBeCancelledOnceAndAPaidOneCannot() {
        PaymentDetails pending = started(paymentService.startPayment(newOrderPayment("50")));
        PaymentDetails paid = started(paymentService.startPayment(newOrderPayment("60")));
        paymentService.recordGatewayEvent(captured(paid, "60"));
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

        assertThatThrownBy(() -> paymentService.recordGatewayEvent(event)).hasMessage("listener failed");

        assertThat(paymentService.findByOrderId(payment.orderId()).orElseThrow().status())
                .isEqualTo(PaymentStatus.PENDING);
        listener.failFromNowOn(false);
        assertThat(paymentService.recordGatewayEvent(event)).isEqualTo(GatewayEventOutcome.APPLIED);
        assertThat(listener.heardAbout(payment.orderId())).containsExactly("PAID " + payment.orderId());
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