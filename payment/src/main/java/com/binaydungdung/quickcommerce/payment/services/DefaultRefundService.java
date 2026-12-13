package com.binaydungdung.quickcommerce.payment.services;

import com.binaydungdung.quickcommerce.payment.api.GatewayEvent;
import com.binaydungdung.quickcommerce.payment.api.GatewayEventOutcome;
import com.binaydungdung.quickcommerce.payment.api.GatewayName;
import com.binaydungdung.quickcommerce.payment.api.PaymentId;
import com.binaydungdung.quickcommerce.payment.api.RefundCompleted;
import com.binaydungdung.quickcommerce.payment.api.RefundDetails;
import com.binaydungdung.quickcommerce.payment.api.RefundId;
import com.binaydungdung.quickcommerce.payment.api.RefundPage;
import com.binaydungdung.quickcommerce.payment.api.RefundReason;
import com.binaydungdung.quickcommerce.payment.api.RefundService;
import com.binaydungdung.quickcommerce.payment.api.RefundStatus;
import com.binaydungdung.quickcommerce.payment.api.RetryRefundFailure;
import com.binaydungdung.quickcommerce.payment.configs.RefundProperties;
import com.binaydungdung.quickcommerce.payment.gateways.GatewayRefund;
import com.binaydungdung.quickcommerce.payment.gateways.RefundReference;
import com.binaydungdung.quickcommerce.payment.models.Payment;
import com.binaydungdung.quickcommerce.payment.models.Refund;
import com.binaydungdung.quickcommerce.payment.repositories.RefundRepository;
import com.binaydungdung.quickcommerce.shared.audit.AuditRecorded;
import com.binaydungdung.quickcommerce.shared.audit.AuditTarget;
import com.binaydungdung.quickcommerce.shared.domain.events.DomainEventPublisher;
import com.binaydungdung.quickcommerce.shared.domain.money.Money;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Slice;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Saves refunds, applies the gateway's answers and webhook events to them, and lets a person send a failed one again.
 * Nothing here calls a gateway: {@link RefundSender} does that between the short transactions it asks for here.
 *
 * <p>Counters: payment.refunds.requested with tag reason, payment.refunds.refunded, payment.refunds.failed (a refund
 * a person has to look at), and payment.refunds.retries (a gateway call that got no answer and is tried again).
 */
@Service
@Transactional(readOnly = true)
public class DefaultRefundService implements RefundService {

    private static final Logger log = LoggerFactory.getLogger(DefaultRefundService.class);

    private final RefundRepository refunds;
    private final TransactionTemplate transactions;
    private final RefundProperties properties;
    private final DomainEventPublisher events;
    private final Clock clock;
    private final MeterRegistry meters;
    private final Counter refunded;
    private final Counter failed;
    private final Counter retries;

    public DefaultRefundService(RefundRepository refunds, PlatformTransactionManager transactionManager,
                                RefundProperties properties, DomainEventPublisher events,
                                Clock clock, MeterRegistry meters) {
        this.refunds = refunds;
        this.transactions = new TransactionTemplate(transactionManager);
        this.properties = properties;
        this.events = events;
        this.clock = clock;
        this.meters = meters;
        this.refunded = Counter.builder("payment.refunds.refunded")
                .description("Refunds whose money the gateway says went back to the customer").register(meters);
        this.failed = Counter.builder("payment.refunds.failed")
                .description("Refunds the gateway refused or could not pay out; a person has to look at them")
                .register(meters);
        this.retries = Counter.builder("payment.refunds.retries")
                .description("Calls to a gateway about a refund that got no answer and are tried again")
                .register(meters);
    }

    /**
     * The payment's refund, saved now as PENDING unless it has one. It runs in the caller's transaction, so the refund
     * is saved with whatever decided it, or not at all.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public RefundDetails request(Payment payment, RefundReason reason) {
        if (refunds.insertIfAbsent(Refund.request(payment, reason, clock.instant())) == 1) {
            requested(reason).increment();
            log.info("Refund of payment {} of order {} for {} {} was requested: {}", payment.getId(),
                    payment.getOrderId(), payment.getAmount().amount(), payment.getAmount().currency(), reason);
        }
        return details(refunds.findByPaymentId(payment.getId()).orElseThrow());
    }

    public Optional<RefundDetails> findByPaymentId(UUID paymentId) {
        return refunds.findByPaymentId(paymentId).map(DefaultRefundService::details);
    }

    /** The refunds of those payments that have one, by payment id, read in one query. */
    public Map<UUID, RefundDetails> findByPaymentIds(Collection<UUID> paymentIds) {
        if (paymentIds.isEmpty()) {
            return Map.of();
        }
        return refunds.findByPaymentIdIn(paymentIds).stream()
                .collect(Collectors.toMap(Refund::getPaymentId, DefaultRefundService::details));
    }

    @Override
    public Optional<RefundDetails> findRefund(RefundId refundId) {
        return refunds.findById(refundId.value()).map(DefaultRefundService::details);
    }

    @Override
    public RefundPage listFailed(int page, int size) {
        Slice<Refund> slice = refunds.findByStatusOrderByFailedAtAscIdAsc(RefundStatus.FAILED,
                PageRequest.of(page, size));
        return new RefundPage(slice.map(DefaultRefundService::details).getContent(), page, size, slice.hasNext());
    }

    @Override
    @Transactional
    public Result<RefundDetails, RetryRefundFailure> retryRefund(RefundId refundId) {
        Refund refund = refunds.lockById(refundId.value()).orElse(null);
        if (refund == null) {
            return Result.failure(new RetryRefundFailure.RefundNotFound(refundId));
        }
        if (refund.getStatus() != RefundStatus.FAILED) {
            return Result.failure(new RetryRefundFailure.NotFailed(refundId, refund.getStatus()));
        }
        Instant now = clock.instant();
        refund.sendAgain(now);
        log.info("Refund {} of payment {} is sent again as round {}", refund.getId(), refund.getPaymentId(),
                refund.getRound());
        events.publish(AuditRecorded.of("refund.retry-requested", AuditTarget.of("refund", refund.getId()),
                Map.of("paymentId", refund.getPaymentId().toString(), "round", String.valueOf(refund.getRound())),
                now));
        return Result.success(details(refund));
    }

    /**
     * Applies a refund event from a gateway's webhook, in the transaction that recorded the event's id. An event about
     * another round, another gateway or another gateway refund than the refund's own changes nothing.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public GatewayEventOutcome applyEvent(GatewayName gateway, GatewayEvent event) {
        RefundId refundId;
        int round;
        String gatewayRefundId;
        if (event instanceof GatewayEvent.RefundSucceeded succeeded) {
            refundId = succeeded.refundId();
            round = succeeded.round();
            gatewayRefundId = succeeded.gatewayRefundId();
        } else if (event instanceof GatewayEvent.RefundFailed refundFailed) {
            refundId = refundFailed.refundId();
            round = refundFailed.round();
            gatewayRefundId = refundFailed.gatewayRefundId();
        } else {
            throw new IllegalArgumentException("Not a refund event: " + event.getClass().getName());
        }
        Refund refund = refunds.lockById(refundId.value()).orElse(null);
        if (refund == null || refund.getGateway() != gateway) {
            log.warn("{} event {} is for refund {}, which no refund at {} has", gateway, event.eventId(),
                    refundId.value(), gateway);
            return GatewayEventOutcome.IGNORED;
        }
        if (refund.getRound() != round) {
            log.info("{} event {} is about round {} of refund {}, which is at round {}", gateway, event.eventId(),
                    round, refund.getId(), refund.getRound());
            return GatewayEventOutcome.IGNORED;
        }
        if (refund.getGatewayRefundId() != null && !refund.getGatewayRefundId().equals(gatewayRefundId)) {
            log.error("{} event {} says refund {} is {}, but it is {}", gateway, event.eventId(), refund.getId(),
                    gatewayRefundId, refund.getGatewayRefundId());
            return GatewayEventOutcome.IGNORED;
        }
        GatewayRefund answer = event instanceof GatewayEvent.RefundFailed refundFailed
                ? new GatewayRefund(gatewayRefundId, GatewayRefund.Status.FAILED, refundFailed.reason())
                : new GatewayRefund(gatewayRefundId, GatewayRefund.Status.REFUNDED, null);
        return apply(refund, answer, clock.instant()) ? GatewayEventOutcome.APPLIED : GatewayEventOutcome.IGNORED;
    }

    /**
     * Claims up to {@code limit} refunds that are due, in one short transaction. Each is the caller's until its lease
     * ends; another instance's job skips the rows while they are locked and finds them not due afterwards.
     */
    @Transactional(propagation = Propagation.NEVER)
    List<Claim> claimDue(int limit) {
        return transactions.execute(status -> {
            Instant now = clock.instant();
            List<Refund> due = refunds.lockDue(now, limit);
            due.forEach(refund -> refund.claim(now, now.plus(properties.leaseFor())));
            return due.stream().map(Claim::of).toList();
        });
    }

    /** Writes the gateway's answer to a claimed refund, unless a webhook or a later claim changed it in between. */
    @Transactional(propagation = Propagation.NEVER)
    boolean applyAnswer(Claim claim, GatewayRefund answer) {
        return Boolean.TRUE.equals(transactions.execute(status -> {
            Refund refund = refunds.lockById(claim.refundId().value()).orElseThrow();
            if (!refund.stillClaimedBy(claim.attempts(), claim.status())) {
                log.info("Refund {} changed while {} was asked about it; the answer is dropped", refund.getId(),
                        refund.getGateway());
                return false;
            }
            return apply(refund, answer, clock.instant());
        }));
    }

    /** The gateway gave no answer about a claimed refund; the job asks again later, waiting longer each time. */
    @Transactional(propagation = Propagation.NEVER)
    void retryLater(Claim claim, String error) {
        transactions.executeWithoutResult(status -> {
            Refund refund = refunds.lockById(claim.refundId().value()).orElseThrow();
            if (!refund.stillClaimedBy(claim.attempts(), claim.status())) {
                return;
            }
            Instant now = clock.instant();
            refund.retryLater(error, now.plus(properties.retryAfter(refund.getAttempts())), now);
            retries.increment();
        });
    }

    /** True when the answer changed the refund. */
    private boolean apply(Refund refund, GatewayRefund answer, Instant now) {
        RefundStatus before = refund.getStatus();
        switch (answer.status()) {
            case PROCESSING -> {
                if (before != RefundStatus.PENDING && before != RefundStatus.PROCESSING) {
                    return false;
                }
                refund.markProcessing(answer.id(), now.plus(properties.checkEvery()), now);
                if (before == RefundStatus.PENDING) {
                    log.info("{} took refund {} of payment {} as {}", refund.getGateway(), refund.getId(),
                            refund.getPaymentId(), answer.id());
                }
                return true;
            }
            case REFUNDED -> {
                if (before != RefundStatus.PENDING && before != RefundStatus.PROCESSING) {
                    return false;
                }
                refund.markRefunded(answer.id(), now);
                refunded.increment();
                log.info("Refund {} of payment {} of order {} reached the customer", refund.getId(),
                        refund.getPaymentId(), refund.getOrderId());
                events.publish(RefundCompleted.of(details(refund)));
                return true;
            }
            case FAILED -> {
                if (before == RefundStatus.FAILED) {
                    return false;
                }
                refund.markFailed(answer.id(), answer.failureReason(), now);
                failed.increment();
                log.error("Refund {} of payment {} of order {} at {} failed{}: {}", refund.getId(),
                        refund.getPaymentId(), refund.getOrderId(), refund.getGateway(),
                        before == RefundStatus.REFUNDED ? " after it was refunded" : "", refund.getFailureReason());
                return true;
            }
            default -> throw new IllegalStateException("Unknown gateway refund status " + answer.status());
        }
    }

    private Counter requested(RefundReason reason) {
        return Counter.builder("payment.refunds.requested")
                .description("Refunds saved to be sent to the gateway")
                .tag("reason", reason.name())
                .register(meters);
    }

    static RefundDetails details(Refund refund) {
        return new RefundDetails(new RefundId(refund.getId()), new PaymentId(refund.getPaymentId()),
                refund.getOrderId(), refund.getAmount(), refund.getReason(), refund.getStatus(), refund.getGateway(),
                refund.getGatewayRefundId(), refund.getRound(), refund.getAttempts(), refund.getLastError(),
                refund.getFailureReason(), refund.getCreatedAt(), refund.getRefundedAt(), refund.getFailedAt());
    }

    /** What the job needs of a refund it claimed, read before the claim's transaction ended. */
    record Claim(RefundId refundId, RefundStatus status, int attempts, GatewayName gateway, String gatewayPaymentId,
                 String gatewayRefundId, Money amount, RefundReference reference) {

        static Claim of(Refund refund) {
            return new Claim(new RefundId(refund.getId()), refund.getStatus(), refund.getAttempts(),
                    refund.getGateway(), refund.getGatewayPaymentId(), refund.getGatewayRefundId(),
                    refund.getAmount(), new RefundReference(new RefundId(refund.getId()), refund.getRound()));
        }
    }
}
