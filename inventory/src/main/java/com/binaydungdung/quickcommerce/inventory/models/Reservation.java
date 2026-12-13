package com.binaydungdung.quickcommerce.inventory.models;

import com.binaydungdung.quickcommerce.inventory.api.ReservationStatus;
import com.binaydungdung.quickcommerce.shared.persistence.NewEntityTracking;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Units of one or more products held in one store for one order. A reservation starts active and ends once: picked,
 * released or expired. It is ended only by ReservationRepository.end, which changes the row only while it is still
 * active, so a release and the expiry job can never both give the same units back.
 */
@Entity
@Table(schema = "inventory", name = "reservations")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Reservation extends NewEntityTracking {

    @Id
    private UUID id;

    @Column(name = "store_id", nullable = false, updatable = false)
    private UUID storeId;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(schema = "inventory", name = "reservation_items",
            joinColumns = @JoinColumn(name = "reservation_id"))
    @OrderColumn(name = "position")
    private List<ReservedItem> items = new ArrayList<>();

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ReservationStatus status;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** Null once the order is placed: the units are then held until they are picked or released. */
    @Column(name = "expires_at")
    private Instant expiresAt;

    @Column(name = "ended_at")
    private Instant endedAt;

    private Reservation(UUID storeId, List<ReservedItem> items, Instant now, Duration holdFor) {
        if (items.isEmpty()) {
            throw new IllegalArgumentException("a reservation needs at least one item");
        }
        if (holdFor.isNegative() || holdFor.isZero()) {
            throw new IllegalArgumentException("holdFor must be more than zero");
        }
        this.id = UUID.randomUUID();
        this.storeId = Objects.requireNonNull(storeId, "storeId must not be null");
        this.items = new ArrayList<>(items);
        this.status = ReservationStatus.ACTIVE;
        this.createdAt = Objects.requireNonNull(now, "now must not be null");
        this.expiresAt = now.plus(holdFor);
    }

    public static Reservation hold(UUID storeId, List<ReservedItem> items, Instant now, Duration holdFor) {
        return new Reservation(storeId, items, now, holdFor);
    }

    public List<ReservedItem> getItems() {
        return Collections.unmodifiableList(items);
    }

    public boolean isActive() {
        return status == ReservationStatus.ACTIVE;
    }

    /** The hold has run out at this time, whether or not the expiry job has ended it yet. */
    public boolean hasRunOut(Instant now) {
        return expiresAt != null && !now.isBefore(expiresAt);
    }
}