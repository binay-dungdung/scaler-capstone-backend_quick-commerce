package com.binaydungdung.quickcommerce.payment.services;

import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.payment.api.CancelPaymentFailure;
import com.binaydungdung.quickcommerce.payment.api.GatewayEvent;
import com.binaydungdung.quickcommerce.payment.api.GatewayEventOutcome;
import com.binaydungdung.quickcommerce.payment.api.GatewayName;
import com.binaydungdung.quickcommerce.payment.api.PaymentCheckout;
import com.binaydungdung.quickcommerce.payment.api.PaymentDetails;
import com.binaydungdung.quickcommerce.payment.api.PaymentId;
import com.binaydungdung.quickcommerce.payment.api.PaymentListener;
import com.binaydungdung.quickcommerce.payment.api.PaymentService;
import com.binaydungdung.quickcommerce.payment.api.PaymentStatus;
import com.binaydungdung.quickcommerce.payment.api.RefundDetails;
import com.binaydungdung.quickcommerce.payment.api.RefundPaymentFailure;
import com.binaydungdung.quickcommerce.payment.api.RefundReason;
import com.binaydungdung.quickcommerce.payment.api.StartPaymentCommand;
import com.binaydungdung.quickcommerce.payment.api.StartPaymentFailure;
import com.binaydungdung.quickcommerce.payment.configs.PaymentProperties;
import com.binaydungdung.quickcommerce.payment.gateways.CapturedPayment;
import com.binaydungdung.quickcommerce.payment.gateways.CircuitOpenException;
import com.binaydungdung.quickcommerce.payment.gateways.GatewayOrder;
import com.binaydungdung.quickcommerce.payment.gateways.GatewayUnavailableException;
import com.binaydungdung.quickcommerce.payment.gateways.PaymentGateway;
import com.binaydungdung.quickcommerce.payment.gateways.PaymentGateways;
import com.binaydungdung.quickcommerce.payment.models.Payment;
import com.binaydungdung.quickcommerce.payment.repositories.EndedPayment;
import com.binaydungdung.quickcommerce.payment.repositories.PaymentRepository;
import com.binaydungdung.quickcommerce.payment.repositories.RunOutPayment;
import com.binaydungdung.quickcommerce.shared.domain.money.Money;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Database changes are short transactions, and calls to the gateway are made between them, never inside one: a
 * transaction would keep its row locks for as long as the gateway takes to answer. That is why starting a payment and
 * the expiry job use a TransactionTemplate instead of one @Transactional method.
 */
@Service
@Transactional(readOnly = true)
public class DefaultPaymentService implements PaymentService {

    private static final Logger log = LoggerFactory.getLogger(DefaultPaymentService.class);

    private final PaymentRepository payments;
    private final DefaultRefundService refunds;
    private final PaymentGateways gateways;
    private final ObjectProvider<PaymentListener> listeners;
    private final TransactionTemplate transactions;
    private final PaymentProperties properties;
    private final Duration payWithin;
    private final Clock clock;
    private final Counter paidAfterEnd;
    private final Counter amountMismatches;
    private final MeterRegistry meters;

    public DefaultPaymentService(PaymentRepository payments, DefaultRefundService refunds, PaymentGateways gateways,
                                 ObjectProvider<PaymentListener> listeners, PlatformTransactionManager transactionManager,
                                 PaymentProperties properties, Clock clock, MeterRegistry meters) {
        this.payments = payments;
        this.refunds = refunds;
        this.gateways = gateways;
        this.listeners = listeners;
        this.transactions = new TransactionTemplate(transactionManager);
        this.properties = properties;
        this.payWithin = properties.payWithin();
        this.clock = clock;
        this.paidAfterEnd = Counter.builder("payment.payments.paid_after_end")
                .description("Payments the gateway captured after they expired or were cancelled; the money has to "
                        + "go back")
                .register(meters);
        this.amountMismatches = Counter.builder("payment.payments.amount_mismatch")
                .description("Captures whose amount differed from the payment's amount")
                .register(meters);
        this.meters = meters;
    }

    /**
     * Three steps: save the payment without a gateway order, open the gateway order, then attach it. The gateways for
     * new payments are tried in order, the main one first: a gateway that does not answer in time, answers with an
     * error or has its circuit open is passed over for the next one. This is the only place a payment can move to
     * another gateway. Once a gateway order is attached the payment stays with that gateway, and a declined card is
     * reported later by that gateway's webhook, so neither ever leads to another gateway.
     *
     * <p>When no gateway can open the order, the payment stays without a gateway order and the next call tries again.
     * A call that timed out may still have opened an order, so every call but the first asks each gateway for one
     * before opening one. The first call is the one that marked the payment's first gateway call, which also covers a
     * payment that createPayment saved earlier.
     * An order a gateway opened in a call that timed out, while another gateway took the payment, is never shown to
     * the customer, so it cannot be paid.
     */
    @Override
    @Transactional(propagation = Propagation.NEVER)
    public Result<PaymentDetails, StartPaymentFailure> startPayment(StartPaymentCommand command) {
        Saved saved = findOrSave(command);
        Payment payment = saved.payment();
        if (payment.getGatewayOrderId() != null || !payment.isPending()) {
            return Result.success(details(payment));
        }
        PaymentId paymentId = new PaymentId(payment.getId());
        List<PaymentGateway> candidates = gateways.forNewPayments();
        for (int i = 0; i < candidates.size(); i++) {
            PaymentGateway gateway = candidates.get(i);
            Optional<GatewayOrder> gatewayOrder = openOrder(gateway, payment, saved.firstCall());
            if (gatewayOrder.isPresent()) {
                if (i > 0) {
                    startedOnFallback(gateway.name()).increment();
                    log.warn("Payment {} went to the fallback gateway {}", payment.getId(), gateway.name());
                }
                return Result.success(details(attach(payment.getId(), gateway.name(), gatewayOrder.get())));
            }
        }
        return Result.failure(new StartPaymentFailure.GatewayUnavailable(paymentId));
    }

    /** The gateway order the gateway opened for the payment, or empty when the gateway cannot be used now. */
    private Optional<GatewayOrder> openOrder(PaymentGateway gateway, Payment payment, boolean firstCall) {
        PaymentId paymentId = new PaymentId(payment.getId());
        try {
            Optional<GatewayOrder> openedEarlier = firstCall ? Optional.empty() : gateway.findOrder(paymentId);
            return Optional.of(openedEarlier.isPresent() ? openedEarlier.get()
                    : gateway.createOrder(paymentId, payment.getAmount()));
        } catch (CircuitOpenException e) {
            log.info("{} was not asked to open an order for payment {}: {}", gateway.name(), payment.getId(),
                    e.getMessage());
            return Optional.empty();
        } catch (GatewayUnavailableException e) {
            log.warn("{} order for payment {} could not be opened: {}", gateway.name(), payment.getId(),
                    e.getMessage());
            return Optional.empty();
        }
    }

    /**
     * Attaches the gateway order unless another call for the same payment attached one first; then that one stays,
     * and the order opened here is never shown to the customer.
     */
    private Payment attach(UUID paymentId, GatewayName gateway, GatewayOrder gatewayOrder) {
        return transactions.execute(status -> {
            Payment locked = payments.lockById(paymentId).orElseThrow();
            if (locked.getGatewayOrderId() == null) {
                locked.attachGatewayOrder(gateway, gatewayOrder.id(), gatewayOrder.clientSecret(), clock.instant());
                log.info("Payment {} of order {} has {} order {}", locked.getId(), locked.getOrderId(), gateway,
                        gatewayOrder.id());
            }
            return locked;
        });
    }

    private Counter startedOnFallback(GatewayName gateway) {
        return Counter.builder("payment.payments.started_on_fallback")
                .description("Payments whose gateway order a fallback gateway opened, because the gateways before it "
                        + "could not")
                .tag("gateway", gateway.name())
                .register(meters);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public PaymentDetails createPayment(StartPaymentCommand command) {
        Optional<Payment> existing = payments.findByOrderId(command.orderId());
        if (existing.isPresent()) {
            return details(requireSame(existing.get(), command));
        }
        Payment payment = newPayment(command);
        payments.save(payment);
        logStarted(payment);
        return details(payment);
    }

    @Override
    public Optional<PaymentDetails> findByOrderId(UUID orderId) {
        return payments.findByOrderId(orderId).map(this::details);
    }

    @Override
    public List<PaymentDetails> findByOrderIds(Collection<UUID> orderIds) {
        if (orderIds.isEmpty()) {
            return List.of();
        }
        List<Payment> found = payments.findByOrderIdIn(orderIds);
        Map<UUID, RefundDetails> refundsByPayment = refunds.findByPaymentIds(found.stream()
                .filter(payment -> payment.getPaidAt() != null)
                .map(Payment::getId)
                .toList());
        return found.stream().map(payment -> details(payment, refundsByPayment.get(payment.getId()))).toList();
    }

    @Override
    @Transactional
    public Result<PaymentDetails, CancelPaymentFailure> cancelPayment(UUID orderId) {
        Payment payment = payments.lockByOrderId(orderId).orElse(null);
        if (payment == null) {
            return Result.failure(new CancelPaymentFailure.PaymentNotFound(orderId));
        }
        if (payment.getStatus() == PaymentStatus.PAID) {
            return Result.failure(new CancelPaymentFailure.AlreadyPaid(new PaymentId(payment.getId())));
        }
        if (payment.isPending()) {
            payment.markCancelled(clock.instant());
            log.info("Payment {} of order {} was cancelled", payment.getId(), orderId);
        }
        return Result.success(details(payment));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Result<RefundDetails, RefundPaymentFailure> refundPayment(UUID orderId) {
        Payment payment = payments.findByOrderId(orderId).orElse(null);
        if (payment == null) {
            return Result.failure(new RefundPaymentFailure.PaymentNotFound(orderId));
        }
        if (payment.getStatus() != PaymentStatus.PAID) {
            return Result.failure(new RefundPaymentFailure.NotPaid(new PaymentId(payment.getId()),
                    payment.getStatus()));
        }
        return Result.success(refunds.request(payment, RefundReason.ORDER_CANCELLED));
    }

    @Override
    @Transactional
    public GatewayEventOutcome recordGatewayEvent(GatewayName gateway, GatewayEvent event) {
        Instant now = clock.instant();
        if (payments.recordEvent(gateway.name(), event.eventId(), typeOf(event), now) == 0) {
            log.info("{} event {} was already handled", gateway, event.eventId());
            return GatewayEventOutcome.DUPLICATE;
        }
        if (event instanceof GatewayEvent.RefundSucceeded || event instanceof GatewayEvent.RefundFailed) {
            return refunds.applyEvent(gateway, event);
        }
        String gatewayOrderId = event instanceof GatewayEvent.PaymentCaptured captured
                ? captured.gatewayOrderId() : ((GatewayEvent.PaymentAttemptFailed) event).gatewayOrderId();
        Payment payment = payments.lockByGatewayOrderId(gateway, gatewayOrderId).orElse(null);
        if (payment == null) {
            log.warn("{} event {} is for order {}, which no payment has", gateway, event.eventId(), gatewayOrderId);
            return GatewayEventOutcome.IGNORED;
        }
        if (event instanceof GatewayEvent.PaymentCaptured captured) {
            return capture(payment, captured.gatewayPaymentId(), captured.amount(), now);
        }
        GatewayEvent.PaymentAttemptFailed failed = (GatewayEvent.PaymentAttemptFailed) event;
        if (!payment.isPending()) {
            return GatewayEventOutcome.IGNORED;
        }
        payment.recordFailedAttempt(failed.reason(), now);
        log.info("Payment {} attempt {} failed: {}", payment.getId(), failed.gatewayPaymentId(), failed.reason());
        return GatewayEventOutcome.APPLIED;
    }

    /** Up to {@code limit} pending payments whose time ran out and that come after {@code after}. */
    public List<RunOutPayment> findRunOut(RunOutPayment after, int limit) {
        return payments.findRunOut(clock.instant(), after.expiresAt(), after.id(), limit);
    }

    /**
     * Ends one payment whose time ran out. The payment's own gateway is asked first, outside any transaction, because
     * its webhook may have been lost: a payment the customer did pay becomes PAID instead of EXPIRED. Only that gateway
     * is asked, never a fallback. When it cannot be reached, has its circuit open, or is no longer turned on, the
     * payment is left for the next run.
     */
    @Transactional(propagation = Propagation.NEVER)
    public ExpiryOutcome expire(UUID paymentId) {
        Payment payment = payments.findById(paymentId).orElse(null);
        if (payment == null || !payment.isPending()) {
            return ExpiryOutcome.ALREADY_ENDED;
        }
        Optional<CapturedPayment> captured = Optional.empty();
        if (payment.getGatewayOrderId() != null) {
            Optional<PaymentGateway> gateway = gateways.find(payment.getGateway());
            if (gateway.isEmpty()) {
                log.error("Payment {} is at {}, which is not turned on, so it cannot be checked", paymentId,
                        payment.getGateway());
                return ExpiryOutcome.GATEWAY_UNAVAILABLE;
            }
            try {
                captured = gateway.get().findCapturedPayment(payment.getGatewayOrderId());
            } catch (GatewayUnavailableException e) {
                log.warn("{} could not be asked about payment {}: {}", payment.getGateway(), paymentId,
                        e.getMessage());
                return ExpiryOutcome.GATEWAY_UNAVAILABLE;
            }
        }
        Optional<CapturedPayment> paid = captured;
        return transactions.execute(status -> {
            Payment locked = payments.lockById(paymentId).orElseThrow();
            if (!locked.isPending()) {
                return ExpiryOutcome.ALREADY_ENDED;
            }
            Instant now = clock.instant();
            if (paid.isPresent() && capture(locked, paid.get().gatewayPaymentId(), paid.get().amount(), now)
                    == GatewayEventOutcome.APPLIED) {
                return ExpiryOutcome.PAID;
            }
            locked.markExpired(now);
            log.info("Payment {} of order {} expired unpaid", locked.getId(), locked.getOrderId());
            PaymentDetails details = details(locked);
            listeners.orderedStream().forEach(listener -> listener.paymentExpired(details));
            return ExpiryOutcome.EXPIRED;
        });
    }

    /**
     * A capture of a pending payment pays it. A capture of an ended payment is kept on the payment, and its refund is
     * saved in the same transaction, so the money goes back even if the app stops right after. A capture for another
     * amount is never taken as payment: it is logged for someone to look at.
     */
    private GatewayEventOutcome capture(Payment payment, String gatewayPaymentId, Money amount, Instant now) {
        if (!payment.getAmount().equals(amount)) {
            amountMismatches.increment();
            log.error("Gateway captured {} {} for payment {}, which is for {} {}", amount.amount(), amount.currency(),
                    payment.getId(), payment.getAmount().amount(), payment.getAmount().currency());
            return GatewayEventOutcome.IGNORED;
        }
        if (payment.isPending()) {
            payment.markPaid(gatewayPaymentId, now);
            log.info("Payment {} of order {} was paid", payment.getId(), payment.getOrderId());
            PaymentDetails details = details(payment);
            listeners.orderedStream().forEach(listener -> listener.paymentPaid(details));
            return GatewayEventOutcome.APPLIED;
        }
        if (payment.getPaidAt() != null) {
            if (!payment.getGatewayPaymentId().equals(gatewayPaymentId)) {
                log.error("Payment {} was paid twice, by {} and {}", payment.getId(), payment.getGatewayPaymentId(),
                        gatewayPaymentId);
            }
            return GatewayEventOutcome.IGNORED;
        }
        payment.recordPaidAfterEnd(gatewayPaymentId, now);
        paidAfterEnd.increment();
        log.warn("Payment {} of order {} was paid after it was {}; the money goes back", payment.getId(),
                payment.getOrderId(), payment.getStatus());
        refunds.request(payment, RefundReason.PAID_AFTER_END);
        return GatewayEventOutcome.APPLIED;
    }

    /**
     * Up to {@code limit} ended, unpaid payments whose gateway order is still open, that ended after {@code endedAfter}
     * and come after {@code after}.
     */
    public List<EndedPayment> findOrdersToClose(Instant endedAfter, EndedPayment after, int limit) {
        return payments.findOrdersToClose(endedAfter, after.endedAt(), after.id(), limit);
    }

    /** Records that the payment's gateway order was closed; a second call changes nothing. */
    @Transactional
    public void markGatewayOrderClosed(UUID paymentId) {
        payments.markGatewayOrderClosed(paymentId, clock.instant());
    }

    /** Deletes up to {@code limit} webhook events received before the cutoff; see PaymentRepository. */
    @Transactional
    public int deleteEventsReceivedBefore(Instant cutoff, int limit) {
        return payments.deleteEventsReceivedBefore(cutoff, limit);
    }

    /**
     * The order's payment, saved now if it has none, and whether this call is the first to send it to a gateway. A
     * payment that is paid, ended or already has a gateway order needs no gateway call, so it is not marked.
     */
    private Saved findOrSave(StartPaymentCommand command) {
        Saved saved = transactions.execute(status -> {
            Optional<Payment> existing = payments.findByOrderId(command.orderId());
            if (existing.isPresent()) {
                return markFirstCall(requireSame(existing.get(), command));
            }
            Payment payment = newPayment(command);
            try {
                payments.saveAndFlush(payment);
            } catch (DataIntegrityViolationException anotherRequestWon) {
                status.setRollbackOnly();
                return null;
            }
            logStarted(payment);
            return markFirstCall(payment);
        });
        return saved != null ? saved : readExisting(command);
    }

    /** The request that saved the order's payment at the same moment won; its payment is the order's. */
    private Saved readExisting(StartPaymentCommand command) {
        return transactions.execute(status ->
                markFirstCall(requireSame(payments.findByOrderId(command.orderId()).orElseThrow(), command)));
    }

    private Saved markFirstCall(Payment payment) {
        if (payment.getGatewayOrderId() != null || !payment.isPending()) {
            return new Saved(payment, false);
        }
        return new Saved(payment, payments.markFirstGatewayCall(payment.getId(), clock.instant()) == 1);
    }

    private Payment newPayment(StartPaymentCommand command) {
        Instant now = clock.instant();
        return Payment.start(command.orderId(), command.accountId().value(), command.amount(), now,
                now.plus(payWithin));
    }

    private static void logStarted(Payment payment) {
        log.info("Payment {} of order {} started for {} {}", payment.getId(), payment.getOrderId(),
                payment.getAmount().amount(), payment.getAmount().currency());
    }

    /** An order is paid once, by its customer, for one amount; anything else is a bug in the caller. */
    private static Payment requireSame(Payment payment, StartPaymentCommand command) {
        if (!payment.getAccountId().equals(command.accountId().value())
                || !payment.getAmount().equals(command.amount())) {
            throw new IllegalArgumentException("Order " + command.orderId()
                    + " already has a payment for another account or amount");
        }
        return payment;
    }

    private static String typeOf(GatewayEvent event) {
        if (event instanceof GatewayEvent.PaymentCaptured) {
            return "payment.captured";
        }
        if (event instanceof GatewayEvent.PaymentAttemptFailed) {
            return "payment.failed";
        }
        return event instanceof GatewayEvent.RefundSucceeded ? "refund.succeeded" : "refund.failed";
    }

    /** Only a payment the gateway captured can have a refund, so the others are not looked up. */
    private PaymentDetails details(Payment payment) {
        RefundDetails refund = payment.getPaidAt() == null ? null
                : refunds.findByPaymentId(payment.getId()).orElse(null);
        return details(payment, refund);
    }

    private PaymentDetails details(Payment payment, RefundDetails refund) {
        return new PaymentDetails(new PaymentId(payment.getId()), payment.getOrderId(),
                new AccountId(payment.getAccountId()), payment.getAmount(), payment.getStatus(), payment.getGateway(),
                payment.getGatewayOrderId(), payment.getGatewayPaymentId(), payment.getFailedAttempts(),
                payment.getLastFailureReason(), payment.getCreatedAt(), payment.getExpiresAt(), payment.getPaidAt(),
                refund, checkout(payment));
    }

    /** Only a payment the customer can still pay has a checkout, so the app never opens one that is over. */
    private PaymentCheckout checkout(Payment payment) {
        if (!payment.canBePaid(clock.instant())) {
            return null;
        }
        return new PaymentCheckout(payment.getGateway(), payment.getGatewayOrderId(),
                properties.publicKey(payment.getGateway()), payment.getClientSecret());
    }

    /** firstCall is true when no gateway was asked to open an order for the payment before this call. */
    private record Saved(Payment payment, boolean firstCall) {
    }

    public enum ExpiryOutcome {
        EXPIRED,
        /** The gateway had captured the money; its webhook never came. */
        PAID,
        ALREADY_ENDED,
        /** The payment's gateway could not be reached or is not turned on. */
        GATEWAY_UNAVAILABLE
    }
}