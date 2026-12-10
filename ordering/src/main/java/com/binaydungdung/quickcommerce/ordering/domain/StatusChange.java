package com.binaydungdung.quickcommerce.ordering.domain;

import com.binaydungdung.quickcommerce.ordering.api.OrderStatus;
import com.binaydungdung.quickcommerce.ordering.api.StatusChangeSource;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * One row of an order's history. Rows are only ever added. changedBy is the account of the customer, store staff or
 * rider who made the change, and null when the payment made it. Rows written before the source was recorded have
 * neither.
 */
@Embeddable
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class StatusChange {

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private OrderStatus status;

    @Column(name = "changed_at", nullable = false)
    private Instant changedAt;

    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private StatusChangeSource source;

    @Column(name = "changed_by")
    private UUID changedBy;

    StatusChange(OrderStatus status, Instant changedAt, StatusChangeSource source, UUID changedBy) {
        this.status = Objects.requireNonNull(status, "status must not be null");
        this.changedAt = Objects.requireNonNull(changedAt, "changedAt must not be null");
        this.source = Objects.requireNonNull(source, "source must not be null");
        if ((source == StatusChangeSource.PAYMENT) != (changedBy == null)) {
            throw new IllegalArgumentException(source == StatusChangeSource.PAYMENT
                    ? "a payment's change has no account" : source + " change needs the account that made it");
        }
        this.changedBy = changedBy;
    }
}