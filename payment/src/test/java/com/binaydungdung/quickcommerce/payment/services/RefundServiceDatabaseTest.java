package com.binaydungdung.quickcommerce.payment.services;

import com.binaydungdung.quickcommerce.payment.TestPayments;
import com.binaydungdung.quickcommerce.payment.api.GatewayEvent;
import com.binaydungdung.quickcommerce.payment.api.GatewayEventOutcome;
import com.binaydungdung.quickcommerce.payment.api.GatewayName;
import com.binaydungdung.quickcommerce.payment.api.PaymentDetails;
import com.binaydungdung.quickcommerce.payment.api.PaymentService;
import com.binaydungdung.quickcommerce.payment.api.PaymentStatus;
import com.binaydungdung.quickcommerce.payment.api.RefundCompleted;
import com.binaydungdung.quickcommerce.payment.api.RefundDetails;
import com.binaydungdung.quickcommerce.payment.api.RefundId;
import com.binaydungdung.quickcommerce.payment.api.RefundPaymentFailure;
import com.binaydungdung.quickcommerce.payment.api.RefundReason;
import com.binaydungdung.quickcommerce.payment.api.RefundService;
import com.binaydungdung.quickcommerce.payment.api.RefundStatus;
import com.binaydungdung.quickcommerce.payment.api.RetryRefundFailure;
import com.binaydungdung.quickcommerce.payment.configs.PaymentConfiguration;
import com.binaydungdung.quickcommerce.payment.gateways.GatewayOrder;
import com.binaydungdung.quickcommerce.payment.gateways.GatewayRefund;
import com.binaydungdung.quickcommerce.payment.gateways.GatewayUnavailableException;
import com.binaydungdung.quickcommerce.payment.gateways.PaymentGateway;
import com.binaydungdung.quickcommerce.payment.gateways.RefundReference;
import com.binaydungdung.quickcommerce.shared.audit.AuditRecorded;
import com.binaydungdung.quickcommerce.shared.audit.AuditTarget;
import com.binaydungdung.quickcommerce.shared.domain.events.DomainEvent;
import com.binaydungdung.quickcommerce.shared.domain.events.DomainEventPublisher;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import com.binaydungdung.quickcommerce.shared.testing.MovableClock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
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

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

import static com.binaydungdung.quickcommerce.payment.TestPayments.NOW;
import static com.binaydungdung.quickcommerce.payment.TestPayments.newOrderPayment;
import static com.binaydungdung.quickcommerce.payment.TestPayments.rupees;
import static com.binaydungdung.quickcommerce.payment.services.PaymentServiceDatabaseTest.captured;
import static com.binaydungdung.quickcommerce.payment.services.PaymentServiceDatabaseTest.newEventId;
import static com.binaydungdung.quickcommerce.payment.services.PaymentServiceDatabaseTest.started;
import static com.binaydungdung.quickcommerce.payment.services.PaymentServiceDatabaseTest.success;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Refunds on a real database: saving them, the refund job against a mocked gateway, webhook events and sending a
 * failed one again. Every test starts with no refunds, so the job sees only the test's own.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({DefaultPaymentService.class, DefaultRefundService.class, PaymentConfiguration.class,
        RecordingPaymentListener.class})
class RefundServiceDatabaseTest {

    private static final Duration LEASE = Duration.ofMinutes(2);
    private static final Duration CHECK_EVERY = Duration.ofHours(6);

    @MockitoBean
    private PaymentGateway gateway;
    @MockitoBean
    private DomainEventPublisher events;
    @Autowired
    private PaymentService paymentService;
    @Autowired
    private RefundService refundService;
    @Autowired
    private DefaultRefundService refunds;
    @Autowired
    private RefundSender refundSender;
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
        jdbc.update("DELETE FROM payment.refunds");
        clock.moveTo(NOW);
        when(gateway.name()).thenReturn(GatewayName.SIMULATED);
        when(gateway.createOrder(any(), any())).thenAnswer(call -> new GatewayOrder("order_" + UUID.randomUUID()));
        when(gateway.findOrder(any())).thenReturn(Optional.empty());
    }

    @Test
    void refundPaymentShouldRefundPaidPaymentOnceInCallersTransaction() {
        PaymentDetails paid = paid("149.50");

        RefundDetails refund = success(inTransaction(() -> paymentService.refundPayment(paid.orderId())));
        RefundDetails again = success(inTransaction(() -> paymentService.refundPayment(paid.orderId())));

        assertThat(refund.status()).isEqualTo(RefundStatus.PENDING);
        assertThat(refund.reason()).isEqualTo(RefundReason.ORDER_CANCELLED);
        assertThat(refund.paymentId()).isEqualTo(paid.id());
        assertThat(refund.orderId()).isEqualTo(paid.orderId());
        assertThat(refund.amount()).isEqualTo(rupees("149.50"));
        assertThat(refund.gateway()).isEqualTo(GatewayName.SIMULATED);
        assertThat(refund.round()).isEqualTo(1);
        assertThat(refund.createdAt()).isEqualTo(NOW);
        assertThat(again).isEqualTo(refund);
        assertThat(paymentService.findByOrderId(paid.orderId()).orElseThrow().refund()).isEqualTo(refund);
        assertThat(paymentService.findByOrderIds(List.of(paid.orderId())).get(0).refund()).isEqualTo(refund);
        assertThatThrownBy(() -> paymentService.refundPayment(paid.orderId()))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test
    void refundPaymentWhenRolledBackShouldLeaveNoRefund() {
        PaymentDetails paid = paid("50");

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            paymentService.refundPayment(paid.orderId());
            status.setRollbackOnly();
        });

        assertThat(paymentService.findByOrderId(paid.orderId()).orElseThrow().refund()).isNull();
    }

    @Test
    void refundPaymentWhenNotPaidShouldRefuse() {
        PaymentDetails pending = started(paymentService.startPayment(newOrderPayment("50")));
        UUID unknownOrder = UUID.randomUUID();

        assertThat(inTransaction(() -> paymentService.refundPayment(pending.orderId()))).isEqualTo(
                Result.failure(new RefundPaymentFailure.NotPaid(pending.id(), PaymentStatus.PENDING)));
        assertThat(inTransaction(() -> paymentService.refundPayment(unknownOrder))).isEqualTo(
                Result.failure(new RefundPaymentFailure.PaymentNotFound(unknownOrder)));
    }

    @Test
    void recordGatewayEventWhenPaidAfterEndShouldRefundOnItsOwn() {
        PaymentDetails payment = started(paymentService.startPayment(newOrderPayment("50")));
        paymentService.cancelPayment(payment.orderId());

        paymentService.recordGatewayEvent(GatewayName.SIMULATED, captured(payment, "50"));

        RefundDetails refund = paymentService.findByOrderId(payment.orderId()).orElseThrow().refund();
        assertThat(refund.reason()).isEqualTo(RefundReason.PAID_AFTER_END);
        assertThat(refund.status()).isEqualTo(RefundStatus.PENDING);
        assertThat(refund.amount()).isEqualTo(rupees("50"));
    }

    @Test
    void sendDueShouldSendRefundToCapturingGatewayAndWebhookShouldFinishIt() {
        PaymentDetails paid = paid("149.50");
        RefundDetails refund = refundOf(paid);
        when(gateway.refund(anyString(), any(), any()))
                .thenReturn(new GatewayRefund("rfnd_1", GatewayRefund.Status.PROCESSING, null));

        RefundSender.Run run = refundSender.sendDue();

        RefundDetails sent = find(refund.id());
        assertThat(run).isEqualTo(new RefundSender.Run(1, 0));
        assertThat(sent.status()).isEqualTo(RefundStatus.PROCESSING);
        assertThat(sent.gatewayRefundId()).isEqualTo("rfnd_1");
        assertThat(sent.attempts()).isEqualTo(1);
        assertThat(nextAttemptAt(refund.id())).isEqualTo(NOW.plus(CHECK_EVERY));
        verify(gateway).refund(paid.gatewayPaymentId(), rupees("149.50"), new RefundReference(refund.id(), 1));

        GatewayEvent succeeded = new GatewayEvent.RefundSucceeded(newEventId(), refund.id(), 1, "rfnd_1");
        clock.moveBy(Duration.ofMinutes(3));
        assertThat(paymentService.recordGatewayEvent(GatewayName.SIMULATED, succeeded))
                .isEqualTo(GatewayEventOutcome.APPLIED);
        assertThat(paymentService.recordGatewayEvent(GatewayName.SIMULATED, succeeded))
                .isEqualTo(GatewayEventOutcome.DUPLICATE);
        RefundDetails done = find(refund.id());
        assertThat(done.status()).isEqualTo(RefundStatus.REFUNDED);
        assertThat(done.refundedAt()).isEqualTo(NOW.plus(Duration.ofMinutes(3)));
        assertThat(refundSender.sendDue()).isEqualTo(new RefundSender.Run(0, 0));
        assertThat(refundsCompleted()).singleElement().usingRecursiveComparison().ignoringFields("eventId")
                .isEqualTo(RefundCompleted.of(done));
    }

    @Test
    void recordGatewayEventWhenBeforeJobSavedAnswerShouldStillFindRefund() {
        RefundDetails refund = refundOf(paid("50"));

        assertThat(paymentService.recordGatewayEvent(GatewayName.SIMULATED,
                new GatewayEvent.RefundSucceeded(newEventId(), refund.id(), 1, "rfnd_fast")))
                .isEqualTo(GatewayEventOutcome.APPLIED);

        RefundDetails done = find(refund.id());
        assertThat(done.status()).isEqualTo(RefundStatus.REFUNDED);
        assertThat(done.gatewayRefundId()).isEqualTo("rfnd_fast");
        assertThat(refundSender.sendDue()).isEqualTo(new RefundSender.Run(0, 0));
        verify(gateway, never()).refund(anyString(), any(), any());
    }

    @Test
    void sendDueWhenNoAnswerShouldSendAgainLaterWithSameKey() {
        RefundDetails refund = refundOf(paid("50"));
        when(gateway.refund(anyString(), any(), any()))
                .thenThrow(new GatewayUnavailableException("read timed out"))
                .thenThrow(new GatewayUnavailableException("read timed out"))
                .thenReturn(new GatewayRefund("rfnd_1", GatewayRefund.Status.PROCESSING, null));

        assertThat(refundSender.sendDue()).isEqualTo(new RefundSender.Run(0, 1));
        RefundDetails waiting = find(refund.id());
        assertThat(waiting.status()).isEqualTo(RefundStatus.PENDING);
        assertThat(waiting.lastError()).isEqualTo("read timed out");
        assertThat(nextAttemptAt(refund.id())).isEqualTo(NOW.plusSeconds(30));
        assertThat(refundSender.sendDue()).isEqualTo(new RefundSender.Run(0, 0));

        clock.moveBy(Duration.ofSeconds(30));
        refundSender.sendDue();
        assertThat(nextAttemptAt(refund.id())).isEqualTo(NOW.plusSeconds(30 + 60));

        clock.moveBy(Duration.ofSeconds(60));
        refundSender.sendDue();
        assertThat(find(refund.id()).status()).isEqualTo(RefundStatus.PROCESSING);
        verify(gateway, times(3)).refund(anyString(), any(), eq(new RefundReference(refund.id(), 1)));
    }

    @Test
    void sendDueWhenRefusedShouldFailAndRetryShouldStartNextRound() {
        RefundDetails refund = refundOf(paid("50"));
        when(gateway.refund(anyString(), any(), any()))
                .thenReturn(GatewayRefund.refused("Your account does not have enough balance"))
                .thenReturn(new GatewayRefund("rfnd_2", GatewayRefund.Status.PROCESSING, null));
        refundSender.sendDue();

        RefundDetails failed = find(refund.id());
        assertThat(failed.status()).isEqualTo(RefundStatus.FAILED);
        assertThat(failed.failureReason()).isEqualTo("Your account does not have enough balance");
        assertThat(failed.failedAt()).isEqualTo(NOW);
        assertThat(refundService.listFailed(0, 20).refunds()).containsExactly(failed);

        RefundDetails retried = success(refundService.retryRefund(refund.id()));
        assertThat(retried.status()).isEqualTo(RefundStatus.PENDING);
        assertThat(retried.round()).isEqualTo(2);
        assertThat(retried.lastError()).isEqualTo("Round 1 failed: Your account does not have enough balance");
        assertThat(refundService.listFailed(0, 20).refunds()).isEmpty();
        assertThat(refundService.retryRefund(refund.id())).isEqualTo(
                Result.failure(new RetryRefundFailure.NotFailed(refund.id(), RefundStatus.PENDING)));
        RefundId unknown = new RefundId(UUID.randomUUID());
        assertThat(refundService.retryRefund(unknown))
                .isEqualTo(Result.failure(new RetryRefundFailure.RefundNotFound(unknown)));

        refundSender.sendDue();
        assertThat(find(refund.id()).gatewayRefundId()).isEqualTo("rfnd_2");
        verify(gateway).refund(anyString(), any(), eq(new RefundReference(refund.id(), 2)));
        assertThat(published(AuditRecorded.class)).singleElement().satisfies(record -> {
            assertThat(record.action()).isEqualTo("refund.retry-requested");
            assertThat(record.target()).isEqualTo(AuditTarget.of("refund", refund.id().value()));
            assertThat(record.details())
                    .isEqualTo(Map.of("paymentId", refund.paymentId().value().toString(), "round", "2"));
        });
    }

    @Test
    void sendDueWhenWebhookMissingShouldCheckWithGateway() {
        RefundDetails refund = refundOf(paid("50"));
        when(gateway.refund(anyString(), any(), any()))
                .thenReturn(new GatewayRefund("rfnd_1", GatewayRefund.Status.PROCESSING, null));
        when(gateway.findRefund("rfnd_1"))
                .thenReturn(new GatewayRefund("rfnd_1", GatewayRefund.Status.PROCESSING, null))
                .thenReturn(new GatewayRefund("rfnd_1", GatewayRefund.Status.REFUNDED, null));
        refundSender.sendDue();
        clock.moveBy(CHECK_EVERY.minusSeconds(1));
        refundSender.sendDue();
        verify(gateway, never()).findRefund(anyString());

        clock.moveBy(Duration.ofSeconds(1));
        assertThat(refundSender.sendDue()).isEqualTo(new RefundSender.Run(0, 1));
        assertThat(find(refund.id()).status()).isEqualTo(RefundStatus.PROCESSING);
        assertThat(nextAttemptAt(refund.id())).isEqualTo(NOW.plus(CHECK_EVERY).plus(CHECK_EVERY));

        assertThat(refundsCompleted()).isEmpty();
        clock.moveBy(CHECK_EVERY);
        assertThat(refundSender.sendDue()).isEqualTo(new RefundSender.Run(1, 0));
        assertThat(find(refund.id()).status()).isEqualTo(RefundStatus.REFUNDED);
        assertThat(refundsCompleted()).singleElement().usingRecursiveComparison().ignoringFields("eventId")
                .isEqualTo(RefundCompleted.of(find(refund.id())));
    }

    @Test
    void recordGatewayEventWhenOtherRoundRefundOrGatewayShouldChangeNothing() {
        RefundDetails refund = refundOf(paid("50"));
        when(gateway.refund(anyString(), any(), any()))
                .thenReturn(GatewayRefund.refused("balance"))
                .thenReturn(new GatewayRefund("rfnd_2", GatewayRefund.Status.PROCESSING, null));
        refundSender.sendDue();
        success(refundService.retryRefund(refund.id()));
        refundSender.sendDue();

        assertThat(paymentService.recordGatewayEvent(GatewayName.SIMULATED,
                new GatewayEvent.RefundSucceeded(newEventId(), refund.id(), 1, "rfnd_1")))
                .isEqualTo(GatewayEventOutcome.IGNORED);
        assertThat(paymentService.recordGatewayEvent(GatewayName.SIMULATED,
                new GatewayEvent.RefundSucceeded(newEventId(), refund.id(), 2, "rfnd_other")))
                .isEqualTo(GatewayEventOutcome.IGNORED);
        assertThat(paymentService.recordGatewayEvent(GatewayName.RAZORPAY,
                new GatewayEvent.RefundSucceeded(newEventId(), refund.id(), 2, "rfnd_2")))
                .isEqualTo(GatewayEventOutcome.IGNORED);
        assertThat(paymentService.recordGatewayEvent(GatewayName.SIMULATED,
                new GatewayEvent.RefundSucceeded(newEventId(), new RefundId(UUID.randomUUID()), 1, "rfnd_2")))
                .isEqualTo(GatewayEventOutcome.IGNORED);
        assertThat(find(refund.id()).status()).isEqualTo(RefundStatus.PROCESSING);
        assertThat(refundsCompleted()).isEmpty();
    }

    @Test
    void recordGatewayEventWhenBankReturnsMoneyShouldFailAndIgnoreLateSuccess() {
        RefundDetails refund = refundOf(paid("50"));
        paymentService.recordGatewayEvent(GatewayName.SIMULATED,
                new GatewayEvent.RefundSucceeded(newEventId(), refund.id(), 1, "rfnd_1"));
        clock.moveBy(Duration.ofDays(3));

        assertThat(paymentService.recordGatewayEvent(GatewayName.SIMULATED, new GatewayEvent.RefundFailed(
                newEventId(), refund.id(), 1, "rfnd_1", "expired_or_canceled_card")))
                .isEqualTo(GatewayEventOutcome.APPLIED);
        assertThat(paymentService.recordGatewayEvent(GatewayName.SIMULATED,
                new GatewayEvent.RefundSucceeded(newEventId(), refund.id(), 1, "rfnd_1")))
                .isEqualTo(GatewayEventOutcome.IGNORED);

        RefundDetails failed = find(refund.id());
        assertThat(failed.status()).isEqualTo(RefundStatus.FAILED);
        assertThat(failed.failureReason()).isEqualTo("expired_or_canceled_card");
        assertThat(failed.refundedAt()).isEqualTo(NOW);
        assertThat(failed.failedAt()).isEqualTo(NOW.plus(Duration.ofDays(3)));
        assertThat(refundsCompleted()).hasSize(1);
    }

    @Test
    void applyAnswerWhenClaimRanOutShouldDropItForNewerClaim() {
        RefundDetails refund = refundOf(paid("50"));
        DefaultRefundService.Claim first = refunds.claimDue(10).get(0);
        assertThat(refunds.claimDue(10)).isEmpty();
        clock.moveBy(LEASE);
        DefaultRefundService.Claim second = refunds.claimDue(10).get(0);

        boolean lateAnswer = refunds.applyAnswer(first,
                new GatewayRefund("rfnd_1", GatewayRefund.Status.PROCESSING, null));
        refunds.retryLater(first, "too late");

        assertThat(lateAnswer).isFalse();
        assertThat(second.attempts()).isEqualTo(2);
        RefundDetails now = find(refund.id());
        assertThat(now.status()).isEqualTo(RefundStatus.PENDING);
        assertThat(now.lastError()).isNull();
        assertThat(refunds.applyAnswer(second, new GatewayRefund("rfnd_1", GatewayRefund.Status.PROCESSING, null)))
                .isTrue();
    }

    @Test
    void sendDueWhenGatewayTurnedOffShouldWaitAndSendOthers() {
        PaymentDetails atRazorpay = paid("50");
        jdbc.update("UPDATE payment.payments SET gateway = 'RAZORPAY' WHERE id = ?", atRazorpay.id().value());
        RefundDetails stuck = refundOf(atRazorpay);
        RefundDetails other = refundOf(paid("60"));
        when(gateway.refund(anyString(), any(), any()))
                .thenReturn(new GatewayRefund("rfnd_1", GatewayRefund.Status.PROCESSING, null));

        assertThat(refundSender.sendDue()).isEqualTo(new RefundSender.Run(1, 1));

        assertThat(find(stuck.id()).status()).isEqualTo(RefundStatus.PENDING);
        assertThat(find(stuck.id()).lastError()).isEqualTo("RAZORPAY is not turned on");
        assertThat(find(other.id()).status()).isEqualTo(RefundStatus.PROCESSING);
    }

    private PaymentDetails paid(String amount) {
        PaymentDetails payment = started(paymentService.startPayment(newOrderPayment(amount)));
        paymentService.recordGatewayEvent(GatewayName.SIMULATED, captured(payment, amount));
        return paymentService.findByOrderId(payment.orderId()).orElseThrow();
    }

    private RefundDetails refundOf(PaymentDetails payment) {
        return success(inTransaction(() -> paymentService.refundPayment(payment.orderId())));
    }

    private RefundDetails find(RefundId refundId) {
        return refundService.findRefund(refundId).orElseThrow();
    }

    private Instant nextAttemptAt(RefundId refundId) {
        return jdbc.queryForObject("SELECT next_attempt_at FROM payment.refunds WHERE id = ?", Timestamp.class,
                refundId.value()).toInstant();
    }

    private <T> T inTransaction(Supplier<T> work) {
        return new TransactionTemplate(transactionManager).execute(status -> work.get());
    }

    /** The RefundCompleted events published so far in this test, in order. */
    private List<RefundCompleted> refundsCompleted() {
        return published(RefundCompleted.class);
    }

    private <T extends DomainEvent> List<T> published(Class<T> type) {
        ArgumentCaptor<DomainEvent> published = ArgumentCaptor.forClass(DomainEvent.class);
        verify(events, atLeast(0)).publish(published.capture());
        return published.getAllValues().stream().filter(type::isInstance).map(type::cast).toList();
    }
}
