package com.binaydungdung.quickcommerce.inventory.models;

import com.binaydungdung.quickcommerce.inventory.api.MovementKind;
import com.binaydungdung.quickcommerce.inventory.api.WriteOffReason;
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

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * One change to a store's stock, kept for good and never changed. Adding up a product's movements gives its on hand
 * and reserved counts, so the history explains every number in the stock table and shows where units went. A receipt
 * or write-off keeps the account that recorded it; a reservation's movements keep the reservation instead.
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

    @Column(name = "recorded_by", updatable = false)
    private UUID recordedBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    private StockMovement(UUID storeId, UUID productId, MovementKind kind, int quantity,
                          WriteOffReason writeOffReason, UUID reservationId, UUID recordedBy, Instant createdAt) {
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
        this.recordedBy = recordedBy;
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt must not be null");
    }

    public static StockMovement received(UUID storeId, UUID productId, int quantity, UUID recordedBy, Instant now) {
        Objects.requireNonNull(recordedBy, "recordedBy must not be null");
        return new StockMovement(storeId, productId, MovementKind.RECEIVED, quantity, null, null, recordedBy, now);
    }

    public static StockMovement writtenOff(UUID storeId, UUID productId, int quantity, WriteOffReason reason,
                                           UUID recordedBy, Instant now) {
        Objects.requireNonNull(reason, "reason must not be null");
        Objects.requireNonNull(recordedBy, "recordedBy must not be null");
        return new StockMovement(storeId, productId, MovementKind.WRITTEN_OFF, quantity, reason, null, recordedBy,
                now);
    }

    /** RESERVED, PICKED, RELEASED or EXPIRED: a change made for a reservation. */
    public static StockMovement forReservation(MovementKind kind, Reservation reservation, ReservedItem item,
                                               Instant now) {
        if (kind == MovementKind.RECEIVED || kind == MovementKind.WRITTEN_OFF) {
            throw new IllegalArgumentException(kind + " is not a reservation movement");
        }
        return new StockMovement(reservation.getStoreId(), item.getProductId(), kind, item.getQuantity(), null,
                reservation.getId(), null, now);
    }
}