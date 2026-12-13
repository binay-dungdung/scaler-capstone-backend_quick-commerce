package com.binaydungdung.quickcommerce.ordering.services;

import com.binaydungdung.quickcommerce.payment.api.CancelPaymentFailure;
import com.binaydungdung.quickcommerce.payment.api.GatewayEvent;
import com.binaydungdung.quickcommerce.payment.api.GatewayEventOutcome;
import com.binaydungdung.quickcommerce.payment.api.GatewayName;
import com.binaydungdung.quickcommerce.payment.api.PaymentCheckout;
import com.binaydungdung.quickcommerce.payment.api.PaymentDetails;
import com.binaydungdung.quickcommerce.payment.api.PaymentId;
import com.binaydungdung.quickcommerce.payment.api.PaymentService;
import com.binaydungdung.quickcommerce.payment.api.PaymentStatus;
import com.binaydungdung.quickcommerce.payment.api.RefundDetails;
import com.binaydungdung.quickcommerce.payment.api.RefundId;
import com.binaydungdung.quickcommerce.payment.api.RefundPaymentFailure;
import com.binaydungdung.quickcommerce.payment.api.RefundReason;
import com.binaydungdung.quickcommerce.payment.api.RefundStatus;
import com.binaydungdung.quickcommerce.payment.api.StartPaymentCommand;
import com.binaydungdung.quickcommerce.payment.api.StartPaymentFailure;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Clock;
import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The payment module as ordering sees it, in memory, with the payment module's rules on transactions: createPayment
 * and refundPayment need the caller's transaction and startPayment refuses to run inside one. Its gateway opens an
 * order on every call unless the test takes it down. It remembers which orders it was asked to start, cancel or
 * refund, in that order.
 */
class FakePaymentService implements PaymentService {

    static final Duration PAY_WITHIN = Duration.ofMinutes(10);

    private final Map<UUID, PaymentDetails> payments = new ConcurrentHashMap<>();
    private final List<String> calls = new CopyOnWriteArrayList<>();
    private final Clock clock;
    private volatile boolean gatewayDown;

    FakePaymentService(Clock clock) {
        this.clock = clock;
    }

    void takeGatewayDown(boolean down) {
        gatewayDown = down;
    }

    /** "start orderId", "cancel orderId" and "refund orderId", oldest first. */
    List<String> callsFor(UUID orderId) {
        return calls.stream().filter(call -> call.endsWith(orderId.toString())).toList();
    }

    /** The payment as the payment module would have it after the gateway captured the money. */
    PaymentDetails pay(UUID orderId) {
        PaymentDetails payment = payments.get(orderId);
        PaymentDetails paid = new PaymentDetails(payment.id(), orderId, payment.accountId(), payment.amount(),
                PaymentStatus.PAID, payment.gateway(), payment.gatewayOrderId(), "pay_" + orderId, 0, null,
                payment.createdAt(), payment.expiresAt(), clock.instant(), null, null);
        payments.put(orderId, paid);
        return paid;
    }

    /** The payment as the payment module would have it after its time ran out unpaid. */
    PaymentDetails expire(UUID orderId) {
        return end(orderId, PaymentStatus.EXPIRED);
    }

    @Override
    public PaymentDetails createPayment(StartPaymentCommand command) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("createPayment needs the caller's transaction");
        }
        return payments.computeIfAbsent(command.orderId(), orderId -> new PaymentDetails(
                new PaymentId(UUID.randomUUID()), orderId, command.accountId(), command.amount(),
                PaymentStatus.PENDING, null, null, null, 0, null, clock.instant(),
                clock.instant().plus(PAY_WITHIN), null, null, null));
    }

    @Override
    public Result<PaymentDetails, StartPaymentFailure> startPayment(StartPaymentCommand command) {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("startPayment calls the gateway, so it runs outside a transaction");
        }
        calls.add("start " + command.orderId());
        PaymentDetails payment = payments.get(command.orderId());
        if (payment.gatewayOrderId() != null) {
            return Result.success(payment);
        }
        if (gatewayDown) {
            return Result.failure(new StartPaymentFailure.GatewayUnavailable(payment.id()));
        }
        String gatewayOrderId = "order_" + payment.id().value();
        PaymentDetails opened = new PaymentDetails(payment.id(), payment.orderId(), payment.accountId(),
                payment.amount(), payment.status(), GatewayName.SIMULATED, gatewayOrderId, null, 0, null,
                payment.createdAt(), payment.expiresAt(), null, null,
                new PaymentCheckout(GatewayName.SIMULATED, gatewayOrderId, null, null));
        payments.put(command.orderId(), opened);
        return Result.success(opened);
    }

    @Override
    public Optional<PaymentDetails> findByOrderId(UUID orderId) {
        return Optional.ofNullable(payments.get(orderId));
    }

    @Override
    public List<PaymentDetails> findByOrderIds(Collection<UUID> orderIds) {
        return orderIds.stream().map(payments::get).filter(payment -> payment != null).toList();
    }

    @Override
    public Result<PaymentDetails, CancelPaymentFailure> cancelPayment(UUID orderId) {
        calls.add("cancel " + orderId);
        PaymentDetails payment = payments.get(orderId);
        if (payment == null) {
            return Result.failure(new CancelPaymentFailure.PaymentNotFound(orderId));
        }
        if (payment.status() == PaymentStatus.PAID) {
            return Result.failure(new CancelPaymentFailure.AlreadyPaid(payment.id()));
        }
        return Result.success(payment.status() == PaymentStatus.PENDING
                ? end(orderId, PaymentStatus.CANCELLED) : payment);
    }

    /** A PENDING refund of the whole payment, saved once, as the payment module saves it. */
    @Override
    public Result<RefundDetails, RefundPaymentFailure> refundPayment(UUID orderId) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("refundPayment needs the caller's transaction");
        }
        calls.add("refund " + orderId);
        PaymentDetails payment = payments.get(orderId);
        if (payment == null) {
            return Result.failure(new RefundPaymentFailure.PaymentNotFound(orderId));
        }
        if (payment.status() != PaymentStatus.PAID) {
            return Result.failure(new RefundPaymentFailure.NotPaid(payment.id(), payment.status()));
        }
        if (payment.refund() == null) {
            RefundDetails refund = new RefundDetails(new RefundId(UUID.randomUUID()), payment.id(), orderId,
                    payment.amount(), RefundReason.ORDER_CANCELLED, RefundStatus.PENDING, payment.gateway(), null, 1, 0,
                    null, null, clock.instant(), null, null);
            payment = new PaymentDetails(payment.id(), orderId, payment.accountId(), payment.amount(),
                    payment.status(), payment.gateway(), payment.gatewayOrderId(), payment.gatewayPaymentId(),
                    payment.failedAttempts(), payment.lastFailureReason(), payment.createdAt(), payment.expiresAt(),
                    payment.paidAt(), refund, null);
            payments.put(orderId, payment);
        }
        return Result.success(payment.refund());
    }

    @Override
    public GatewayEventOutcome recordGatewayEvent(GatewayName gateway, GatewayEvent event) {
        throw new UnsupportedOperationException("ordering never records gateway events");
    }

    private PaymentDetails end(UUID orderId, PaymentStatus status) {
        PaymentDetails payment = payments.get(orderId);
        PaymentDetails ended = new PaymentDetails(payment.id(), orderId, payment.accountId(), payment.amount(), status,
                payment.gateway(), payment.gatewayOrderId(), null, payment.failedAttempts(),
                payment.lastFailureReason(), payment.createdAt(), payment.expiresAt(), null, null, null);
        payments.put(orderId, ended);
        return ended;
    }
}
