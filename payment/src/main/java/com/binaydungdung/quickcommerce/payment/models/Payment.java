package com.binaydungdung.quickcommerce.payment.models;

import com.binaydungdung.quickcommerce.payment.api.GatewayName;
import com.binaydungdung.quickcommerce.payment.api.PaymentStatus;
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
 * The online payment of one order. It starts PENDING and ends once: PAID, EXPIRED or CANCELLED. It is changed only
 * after PaymentRepository has locked its row, so a webhook and the expiry job that look at it at the same moment act
 * one after the other.
 */
@Entity
@Table(schema = "payment", name = "payments")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Payment extends NewEntityTracking {

    public static final int MAX_REASON_LENGTH = 200;

    @Id
    private UUID id;

    @Column(name = "order_id", nullable = false, updatable = false)
    private UUID orderId;

    @Column(name = "account_id", nullable = false, updatable = false)
    private UUID accountId;

    @Column(nullable = false, updatable = false, precision = 10, scale = 2)
    private BigDecimal amount;

    @Column(nullable = false, updatable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private PaymentStatus status;

    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private GatewayName gateway;

    @Column(name = "gateway_order_id", length = 100)
    private String gatewayOrderId;

    /** Only Stripe gives one. It is never logged, and only the paying customer's app is shown it. */
    @Column(name = "client_secret", length = 200)
    private String clientSecret;

    @Column(name = "gateway_payment_id", length = 100)
    private String gatewayPaymentId;

    @Column(name = "failed_attempts", nullable = false)
    private int failedAttempts;

    @Column(name = "last_failure_reason", length = MAX_REASON_LENGTH)
    private String lastFailureReason;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "expires_at", nullable = false, updatable = false)
    private Instant expiresAt;

    /** Set only by PaymentRepository.markFirstGatewayCall, never written from here. */
    @Column(name = "first_gateway_call_at", insertable = false, updatable = false)
    private Instant firstGatewayCallAt;

    @Column(name = "paid_at")
    private Instant paidAt;

    @Column(name = "ended_at")
    private Instant endedAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    private Payment(UUID orderId, UUID accountId, Money amount, Instant now, Instant expiresAt) {
        if (amount.amount().signum() <= 0) {
            throw new IllegalArgumentException("amount must be more than zero, was " + amount.amount());
        }
        if (!expiresAt.isAfter(now)) {
            throw new IllegalArgumentException("expiresAt must be after now");
        }
        this.id = UUID.randomUUID();
        this.orderId = Objects.requireNonNull(orderId, "orderId must not be null");
        this.accountId = Objects.requireNonNull(accountId, "accountId must not be null");
        this.amount = amount.amount();
        this.currency = amount.currency().getCurrencyCode();
        this.status = PaymentStatus.PENDING;
        this.createdAt = now;
        this.expiresAt = expiresAt;
        this.updatedAt = now;
    }

    /** A PENDING payment that can be paid until expiresAt. It has no gateway, and no gateway order, yet. */
    public static Payment start(UUID orderId, UUID accountId, Money amount, Instant now, Instant expiresAt) {
        return new Payment(orderId, accountId, amount, now, expiresAt);
    }

    public Money getAmount() {
        return new Money(amount, Currency.getInstance(currency));
    }

    public boolean isPending() {
        return status == PaymentStatus.PENDING;
    }

    /** The gateway captured the money after the payment had expired or was cancelled, so it has to go back. */
    public boolean isPaidAfterEnd() {
        return paidAt != null && status != PaymentStatus.PAID;
    }

    /** The time to pay has run out at this time, whether or not the expiry job has ended the payment yet. */
    public boolean hasRunOut(Instant now) {
        return !now.isBefore(expiresAt);
    }

    /** The customer can still pay it on the gateway's checkout screen: it is pending, opened and not run out. */
    public boolean canBePaid(Instant now) {
        return isPending() && gatewayOrderId != null && !hasRunOut(now);
    }

    /**
     * Keeps the first gateway order only: when two requests both opened one, the other is never shown to anybody. From
     * now on the payment belongs to that gateway. clientSecret is null for a gateway whose checkout screen needs only
     * the gateway order id.
     */
    public void attachGatewayOrder(GatewayName gateway, String gatewayOrderId, String clientSecret, Instant now) {
        if (this.gatewayOrderId != null) {
            throw new IllegalStateException("payment " + id + " already has gateway order " + this.gatewayOrderId
                    + " at " + this.gateway);
        }
        this.gateway = Objects.requireNonNull(gateway, "gateway must not be null");
        this.gatewayOrderId = Objects.requireNonNull(gatewayOrderId, "gatewayOrderId must not be null");
        this.clientSecret = clientSecret;
        this.updatedAt = now;
    }

    public void markPaid(String gatewayPaymentId, Instant now) {
        requirePending(PaymentStatus.PAID);
        recordCapture(gatewayPaymentId, now);
        status = PaymentStatus.PAID;
    }

    /**
     * The gateway captured the money after the payment expired or was cancelled. The payment stays ended, and the
     * money has to go back to the customer.
     */
    public void recordPaidAfterEnd(String gatewayPaymentId, Instant now) {
        if (status != PaymentStatus.EXPIRED && status != PaymentStatus.CANCELLED) {
            throw new IllegalStateException("payment " + id + " is " + status + ", not ended");
        }
        if (paidAt != null) {
            throw new IllegalStateException("payment " + id + " was already paid by " + this.gatewayPaymentId);
        }
        recordCapture(gatewayPaymentId, now);
    }

    /** A failed attempt does not end the payment: the customer can try again until it expires. */
    public void recordFailedAttempt(String reason, Instant now) {
        if (!isPending()) {
            throw new IllegalStateException("payment " + id + " is " + status + ", not PENDING");
        }
        failedAttempts++;
        lastFailureReason = reason.length() > MAX_REASON_LENGTH ? reason.substring(0, MAX_REASON_LENGTH) : reason;
        updatedAt = now;
    }

    public void markExpired(Instant now) {
        end(PaymentStatus.EXPIRED, now);
    }

    public void markCancelled(Instant now) {
        end(PaymentStatus.CANCELLED, now);
    }

    private void end(PaymentStatus endStatus, Instant now) {
        requirePending(endStatus);
        status = endStatus;
        endedAt = Objects.requireNonNull(now, "now must not be null");
        updatedAt = now;
    }

    private void recordCapture(String gatewayPaymentId, Instant now) {
        this.gatewayPaymentId = Objects.requireNonNull(gatewayPaymentId, "gatewayPaymentId must not be null");
        this.paidAt = Objects.requireNonNull(now, "now must not be null");
        this.updatedAt = now;
    }

    private void requirePending(PaymentStatus next) {
        if (!isPending()) {
            throw new IllegalStateException("payment " + id + " cannot move from " + status + " to " + next);
        }
    }
}