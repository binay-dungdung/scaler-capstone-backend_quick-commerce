package com.binaydungdung.quickcommerce.payment.service;

import com.binaydungdung.quickcommerce.identity.api.AccountId;
import com.binaydungdung.quickcommerce.payment.api.CancelPaymentFailure;
import com.binaydungdung.quickcommerce.payment.api.GatewayEvent;
import com.binaydungdung.quickcommerce.payment.api.GatewayEventOutcome;
import com.binaydungdung.quickcommerce.payment.api.GatewayName;
import com.binaydungdung.quickcommerce.payment.api.PaymentDetails;
import com.binaydungdung.quickcommerce.payment.api.PaymentId;
import com.binaydungdung.quickcommerce.payment.api.PaymentListener;
import com.binaydungdung.quickcommerce.payment.api.PaymentService;
import com.binaydungdung.quickcommerce.payment.api.PaymentStatus;
import com.binaydungdung.quickcommerce.payment.api.StartPaymentCommand;
import com.binaydungdung.quickcommerce.payment.api.StartPaymentFailure;
import com.binaydungdung.quickcommerce.payment.config.PaymentProperties;
import com.binaydungdung.quickcommerce.payment.domain.Payment;
import com.binaydungdung.quickcommerce.payment.gateway.CapturedPayment;
import com.binaydungdung.quickcommerce.payment.gateway.GatewayOrder;
import com.binaydungdung.quickcommerce.payment.gateway.GatewayUnavailableException;
import com.binaydungdung.quickcommerce.payment.gateway.PaymentGateway;
import com.binaydungdung.quickcommerce.payment.gateway.PaymentGateways;
import com.binaydungdung.quickcommerce.payment.repository.PaymentRepository;
import com.binaydungdung.quickcommerce.shareddomain.money.Money;
import com.binaydungdung.quickcommerce.shareddomain.outcome.Result;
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
import java.util.List;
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
    private final PaymentGateways gateways;
    private final ObjectProvider<PaymentListener> listeners;
    private final TransactionTemplate transactions;
    private final Duration payWithin;
    private final Clock clock;
    private final Counter paidAfterEnd;
    private final Counter amountMismatches;

    public DefaultPaymentService(PaymentRepository payments, PaymentGateways gateways,
                                 ObjectProvider<PaymentListener> listeners, PlatformTransactionManager transactionManager,
                                 PaymentProperties properties, Clock clock, MeterRegistry meters) {
        this.payments = payments;
        this.gateways = gateways;
        this.listeners = listeners;
        this.transactions = new TransactionTemplate(transactionManager);
        this.payWithin = properties.payWithin();
        this.clock = clock;
        this.paidAfterEnd = Counter.builder("payment.payments.paid_after_end")
                .description("Payments the gateway captured after they expired or were cancelled; the money has to "
                        + "go back")
                .register(meters);
        this.amountMismatches = Counter.builder("payment.payments.amount_mismatch")
                .description("Captures whose amount differed from the payment's amount")
                .register(meters);
    }

    /**
     * Three steps: save the payment without a gateway order, open the gateway order at the gateway for new payments,
     * then attach it. When the gateway cannot be reached, the payment stays without a gateway order, and the next call
     * tries again. A call that timed out may still have opened the order, so a retry looks for it before opening one.
     */
    @Override
    @Transactional(propagation = Propagation.NEVER)
    public Result<PaymentDetails, StartPaymentFailure> startPayment(StartPaymentCommand command) {
        Saved saved = findOrSave(command);
        Payment payment = saved.payment();
        if (payment.getGatewayOrderId() != null || !payment.isPending()) {
            return Result.success(details(payment));
        }
        PaymentGateway gateway = gateways.forNewPayments();
        PaymentId paymentId = new PaymentId(payment.getId());
        GatewayOrder gatewayOrder;
        try {
            Optional<GatewayOrder> openedEarlier = saved.isNew() ? Optional.empty() : gateway.findOrder(paymentId);
            gatewayOrder = openedEarlier.isPresent() ? openedEarlier.get()
                    : gateway.createOrder(paymentId, payment.getAmount());
        } catch (GatewayUnavailableException e) {
            log.warn("{} order for payment {} could not be opened: {}", gateway.name(), payment.getId(),
                    e.getMessage());
            return Result.failure(new StartPaymentFailure.GatewayUnavailable(paymentId));
        }
        Payment attached = transactions.execute(status -> {
            Payment locked = payments.lockById(payment.getId()).orElseThrow();
            if (locked.getGatewayOrderId() == null) {
                locked.attachGatewayOrder(gateway.name(), gatewayOrder.id(), clock.instant());
                log.info("Payment {} of order {} has {} order {}", locked.getId(), locked.getOrderId(),
                        gateway.name(), gatewayOrder.id());
            }
            return locked;
        });
        return Result.success(details(attached));
    }

    @Override
    public Optional<PaymentDetails> findByOrderId(UUID orderId) {
        return payments.findByOrderId(orderId).map(DefaultPaymentService::details);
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
    @Transactional
    public GatewayEventOutcome recordGatewayEvent(GatewayName gateway, GatewayEvent event) {
        Instant now = clock.instant();
        if (payments.recordEvent(gateway.name(), event.eventId(), typeOf(event), now) == 0) {
            log.info("{} event {} was already handled", gateway, event.eventId());
            return GatewayEventOutcome.DUPLICATE;
        }
        Payment payment = payments.lockByGatewayOrderId(gateway, event.gatewayOrderId()).orElse(null);
        if (payment == null) {
            log.warn("{} event {} is for order {}, which no payment has", gateway, event.eventId(),
                    event.gatewayOrderId());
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

    /** Ids of up to {@code limit} pending payments whose time ran out. */
    public List<UUID> findRunOut(int limit) {
        return payments.findRunOutIds(clock.instant(), limit);
    }

    /**
     * Ends one payment whose time ran out. The payment's own gateway is asked first, outside any transaction, because
     * its webhook may have been lost: a payment the customer did pay becomes PAID instead of EXPIRED. When that gateway
     * cannot be reached, or is no longer turned on, the payment is left for the next run.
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
     * A capture of a pending payment pays it. A capture of an ended payment is kept on the payment, so that the money
     * can go back. A capture for another amount is never taken as payment: it is logged for someone to look at.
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
        log.warn("Payment {} of order {} was paid after it was {}; the money has to go back", payment.getId(),
                payment.getOrderId(), payment.getStatus());
        return GatewayEventOutcome.APPLIED;
    }

    /** The order's payment, saved now if it has none, and whether this call saved it. */
    private Saved findOrSave(StartPaymentCommand command) {
        Saved saved = transactions.execute(status -> {
            Optional<Payment> existing = payments.findByOrderId(command.orderId());
            if (existing.isPresent()) {
                return new Saved(requireSame(existing.get(), command), false);
            }
            Instant now = clock.instant();
            Payment payment = Payment.start(command.orderId(), command.accountId().value(), command.amount(), now,
                    now.plus(payWithin));
            try {
                payments.saveAndFlush(payment);
            } catch (DataIntegrityViolationException anotherRequestWon) {
                status.setRollbackOnly();
                return null;
            }
            log.info("Payment {} of order {} started for {} {}", payment.getId(), command.orderId(),
                    command.amount().amount(), command.amount().currency());
            return new Saved(payment, true);
        });
        return saved != null ? saved : readExisting(command);
    }

    /** The request that saved the order's payment at the same moment won; its payment is the order's. */
    private Saved readExisting(StartPaymentCommand command) {
        return transactions.execute(status -> new Saved(
                requireSame(payments.findByOrderId(command.orderId()).orElseThrow(), command), false));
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
        return event instanceof GatewayEvent.PaymentCaptured ? "payment.captured" : "payment.failed";
    }

    static PaymentDetails details(Payment payment) {
        return new PaymentDetails(new PaymentId(payment.getId()), payment.getOrderId(),
                new AccountId(payment.getAccountId()), payment.getAmount(), payment.getStatus(), payment.getGateway(),
                payment.getGatewayOrderId(), payment.getGatewayPaymentId(), payment.getFailedAttempts(),
                payment.getLastFailureReason(), payment.getCreatedAt(), payment.getExpiresAt(), payment.getPaidAt());
    }

    /** isNew is true when this call saved the payment, so no gateway order can have been opened for it yet. */
    private record Saved(Payment payment, boolean isNew) {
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