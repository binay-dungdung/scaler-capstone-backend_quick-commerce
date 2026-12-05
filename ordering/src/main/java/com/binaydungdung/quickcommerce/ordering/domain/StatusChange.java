package com.binaydungdung.quickcommerce.ordering.domain;

import com.binaydungdung.quickcommerce.ordering.api.OrderStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.Objects;

/** One row of an order's history. Rows are only ever added. */
@Embeddable
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class StatusChange {

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private OrderStatus status;

    @Column(name = "changed_at", nullable = false)
    private Instant changedAt;

    StatusChange(OrderStatus status, Instant changedAt) {
        this.status = Objects.requireNonNull(status, "status must not be null");
        this.changedAt = Objects.requireNonNull(changedAt, "changedAt must not be null");
    }
}