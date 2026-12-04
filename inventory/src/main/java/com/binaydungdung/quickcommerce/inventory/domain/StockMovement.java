package com.binaydungdung.quickcommerce.inventory.domain;

import com.binaydungdung.quickcommerce.inventory.api.WriteOffReason;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * One change to a store's stock, kept for good and never changed. Adding up a product's movements gives its on hand
 * and reserved counts, so the history explains every number in the stock table and shows where units went.
 */
@Entity
@Table(schema = "inventory", name = "stock_movements")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class StockMovement extends NewEntityTracking {

    @Id
    private UUID id;

    @Column(name = "store_id", nullable = false, updatable = false)
    private UUID storeId;

    @Column(name = "product_id", nullable = false, updatable = false)
    private UUID productId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, updatable = false, length = 20)
    private MovementKind kind;

    @Column(nullable = false, updatable = false)
    private int quantity;

    @Enumerated(EnumType.STRING)
    @Column(name = "write_off_reason", updatable = false, length = 20)
    private WriteOffReason writeOffReason;

    @Column(name = "reservation_id", updatable = false)
    private UUID reservationId;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    private StockMovement(UUID storeId, UUID productId, MovementKind kind, int quantity,
                          WriteOffReason writeOffReason, UUID reservationId, Instant createdAt) {
        if (quantity < 1) {
            throw new IllegalArgumentException("quantity must be at least 1, was " + quantity);
        }
        this.id = UUID.randomUUID();
        this.storeId = Objects.requireNonNull(storeId, "storeId must not be null");
        this.productId = Objects.requireNonNull(productId, "productId must not be null");
        this.kind = kind;
        this.quantity = quantity;
        this.writeOffReason = writeOffReason;
        this.reservationId = reservationId;
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt must not be null");
    }

    public static StockMovement received(UUID storeId, UUID productId, int quantity, Instant now) {
        return new StockMovement(storeId, productId, MovementKind.RECEIVED, quantity, null, null, now);
    }

    public static StockMovement writtenOff(UUID storeId, UUID productId, int quantity, WriteOffReason reason,
                                           Instant now) {
        Objects.requireNonNull(reason, "reason must not be null");
        return new StockMovement(storeId, productId, MovementKind.WRITTEN_OFF, quantity, reason, null, now);
    }

    /** RESERVED, PICKED, RELEASED or EXPIRED: a change made for a reservation. */
    public static StockMovement forReservation(MovementKind kind, Reservation reservation, ReservedItem item,
                                               Instant now) {
        if (kind == MovementKind.RECEIVED || kind == MovementKind.WRITTEN_OFF) {
            throw new IllegalArgumentException(kind + " is not a reservation movement");
        }
        return new StockMovement(reservation.getStoreId(), item.getProductId(), kind, item.getQuantity(), null,
                reservation.getId(), now);
    }
}