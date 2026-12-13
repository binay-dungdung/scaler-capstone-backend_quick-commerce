package com.binaydungdung.quickcommerce.payment.models;

import com.binaydungdung.quickcommerce.payment.api.GatewayName;
import com.binaydungdung.quickcommerce.payment.api.PaymentStatus;
import com.binaydungdung.quickcommerce.payment.api.RefundReason;
import com.binaydungdung.quickcommerce.payment.api.RefundStatus;
import com.binaydungdung.quickcommerce.shared.domain.money.Money;
import com.binaydungdung.quickcommerce.shared.persistence.NewEntityTracking;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Currency;
import java.util.Objects;
import java.util.UUID;

/**
 * The refund of a whole payment to the gateway that captured it. A payment has at most one. It is changed only after
 * RefundRepository has locked its row, so the refund job and a webhook that look at it at the same moment act one
 * after the other.
 *
 * <p>The job claims a due refund by counting an attempt and moving nextAttemptAt forward by a lease, then calls the
 * gateway with no transaction open, then writes the answer only if the refund still shows its claim: the same attempts
 * and the same status. A webhook that changed the refund in between, or another job that claimed it after the lease
 * ran out, wins.
 */
@Entity
@Table(schema = "payment", name = "refunds")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Refund extends NewEntityTracking {

    public static final int MAX_ERROR_LENGTH = 500;
    public static final int MAX_REASON_LENGTH = 200;

    @Id
    private UUID id;

    @Column(name = "payment_id", nullable = false, updatable = false)
    private UUID paymentId;

    @Column(name = "order_id", nullable = false, updatable = false)
    private UUID orderId;

    @Column(nullable = false, updatable = false, precision = 10, scale = 2)
    private BigDecimal amount;

    @Column(nullable = false, updatable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 20)
    private RefundReason reason;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private RefundStatus status;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 20)
    private GatewayName gateway;

    @Column(name = "gateway_payment_id", nullable = false, updatable = false, length = 100)
    private String gatewayPaymentId;

    @Column(name = "gateway_refund_id", length = 100)
    private String gatewayRefundId;

    @Column(nullable = false)
    private int round;

    @Column(nullable = false)
    private int attempts;

    @Column(name = "next_attempt_at")
    private Instant nextAttemptAt;

    @Column(name = "last_error", length = MAX_ERROR_LENGTH)
    private String lastError;

    @Column(name = "failure_reason", length = MAX_REASON_LENGTH)
    private String failureReason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "refunded_at")
    private Instant refundedAt;

    @Column(name = "failed_at")
    private Instant failedAt;

    private Refund(Payment payment, RefundReason reason, Instant now) {
        if (payment.getPaidAt() == null) {
            throw new IllegalArgumentException("payment " + payment.getId() + " was never paid, so nothing goes back");
        }
        if (reason == RefundReason.ORDER_CANCELLED && payment.getStatus() != PaymentStatus.PAID) {
            throw new IllegalArgumentException("payment " + payment.getId() + " is " + payment.getStatus()
                    + "; only a PAID payment is refunded for a cancelled order");
        }
        if (reason == RefundReason.PAID_AFTER_END && !payment.isPaidAfterEnd()) {
            throw new IllegalArgumentException("payment " + payment.getId() + " was not paid after it ended");
        }
        this.id = UUID.randomUUID();
        this.paymentId = payment.getId();
        this.orderId = payment.getOrderId();
        this.amount = payment.getAmount().amount();
        this.currency = payment.getAmount().currency().getCurrencyCode();
        this.reason = Objects.requireNonNull(reason, "reason must not be null");
        this.status = RefundStatus.PENDING;
        this.gateway = payment.getGateway();
        this.gatewayPaymentId = payment.getGatewayPaymentId();
        this.round = 1;
        this.nextAttemptAt = now;
        this.createdAt = now;
        this.updatedAt = now;
    }

    /** A PENDING refund of the whole payment, due at once. */
    public static Refund request(Payment payment, RefundReason reason, Instant now) {
        return new Refund(payment, reason, now);
    }

    public Money getAmount() {
        return new Money(amount, Currency.getInstance(currency));
    }

    /** PENDING and PROCESSING refunds are the job's to send or to ask about. */
    public boolean isWithTheJob() {
        return status == RefundStatus.PENDING || status == RefundStatus.PROCESSING;
    }

    /** The job takes the refund: it counts the attempt and nobody else takes it until the lease ends. */
    public void claim(Instant now, Instant leaseEndsAt) {
        if (!isWithTheJob()) {
            throw new IllegalStateException("refund " + id + " is " + status + ", not the job's");
        }
        attempts++;
        nextAttemptAt = leaseEndsAt;
        updatedAt = now;
    }

    /** True while the refund is as the job's claim left it. */
    public boolean stillClaimedBy(int claimedAttempts, RefundStatus claimedStatus) {
        return attempts == claimedAttempts && status == claimedStatus;
    }

    /** The gateway took the refund; the job asks about it at nextCheckAt unless its webhook comes first. */
    public void markProcessing(String gatewayRefundId, Instant nextCheckAt, Instant now) {
        if (status != RefundStatus.PENDING && status != RefundStatus.PROCESSING) {
            throw new IllegalStateException("refund " + id + " cannot move from " + status + " to PROCESSING");
        }
        attachGatewayRefund(gatewayRefundId);
        status = RefundStatus.PROCESSING;
        nextAttemptAt = Objects.requireNonNull(nextCheckAt, "nextCheckAt must not be null");
        lastError = null;
        updatedAt = now;
    }

    public void markRefunded(String gatewayRefundId, Instant now) {
        if (status != RefundStatus.PENDING && status != RefundStatus.PROCESSING) {
            throw new IllegalStateException("refund " + id + " cannot move from " + status + " to REFUNDED");
        }
        attachGatewayRefund(gatewayRefundId);
        status = RefundStatus.REFUNDED;
        nextAttemptAt = null;
        lastError = null;
        refundedAt = Objects.requireNonNull(now, "now must not be null");
        updatedAt = now;
    }

    /**
     * The gateway refused the refund, which leaves gatewayRefundId null, or could not pay it out. A REFUNDED refund can
     * fail too, when the customer's bank sends the money back; it keeps refundedAt.
     */
    public void markFailed(String gatewayRefundId, String reason, Instant now) {
        if (status == RefundStatus.FAILED) {
            throw new IllegalStateException("refund " + id + " already FAILED");
        }
        if (gatewayRefundId != null) {
            attachGatewayRefund(gatewayRefundId);
        }
        status = RefundStatus.FAILED;
        nextAttemptAt = null;
        failureReason = cut(reason == null || reason.isBlank() ? "unknown" : reason.strip(), MAX_REASON_LENGTH);
        failedAt = Objects.requireNonNull(now, "now must not be null");
        updatedAt = now;
    }

    /** The gateway gave no answer; the job tries again at nextAttemptAt. */
    public void retryLater(String error, Instant nextAttemptAt, Instant now) {
        if (!isWithTheJob()) {
            throw new IllegalStateException("refund " + id + " is " + status + ", not the job's");
        }
        this.lastError = cut(error == null ? "unknown" : error, MAX_ERROR_LENGTH);
        this.nextAttemptAt = Objects.requireNonNull(nextAttemptAt, "nextAttemptAt must not be null");
        this.updatedAt = now;
    }

    /**
     * Sends a FAILED refund again as the next round: a new refund at the gateway, due at once. The failed one's
     * gateway id and reason are kept in lastError.
     */
    public void sendAgain(Instant now) {
        if (status != RefundStatus.FAILED) {
            throw new IllegalStateException("refund " + id + " is " + status + ", not FAILED");
        }
        lastError = cut("Round " + round + (gatewayRefundId == null ? "" : " (" + gatewayRefundId + ")")
                + " failed: " + failureReason, MAX_ERROR_LENGTH);
        round++;
        status = RefundStatus.PENDING;
        gatewayRefundId = null;
        failureReason = null;
        refundedAt = null;
        failedAt = null;
        nextAttemptAt = now;
        updatedAt = now;
    }

    /** A refund keeps the first id the gateway gave it in a round; a different one is a bug somewhere. */
    private void attachGatewayRefund(String gatewayRefundId) {
        Objects.requireNonNull(gatewayRefundId, "gatewayRefundId must not be null");
        if (this.gatewayRefundId != null && !this.gatewayRefundId.equals(gatewayRefundId)) {
            throw new IllegalStateException("refund " + id + " is " + this.gatewayRefundId + " at " + gateway
                    + ", not " + gatewayRefundId);
        }
        this.gatewayRefundId = gatewayRefundId;
    }

    private static String cut(String text, int maxLength) {
        return text.length() > maxLength ? text.substring(0, maxLength) : text;
    }
}
