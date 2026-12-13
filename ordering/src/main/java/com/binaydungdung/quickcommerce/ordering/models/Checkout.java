package com.binaydungdung.quickcommerce.ordering.models;

import com.binaydungdung.quickcommerce.shared.domain.money.Money;
import com.binaydungdung.quickcommerce.shared.persistence.NewEntityTracking;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Embedded;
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

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * A customer's cart at today's prices, with its units held in the store by one inventory reservation. It starts open
 * and ends once: ordered or replaced. An open checkout whose hold ran out stays open in the table, but can no longer
 * be ordered. The database allows one open checkout per account.
 */
@Entity
@Table(schema = "ordering", name = "checkouts")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Checkout extends NewEntityTracking {

    @Id
    private UUID id;

    @Column(name = "account_id", nullable = false, updatable = false)
    private UUID accountId;

    @Column(name = "store_id", nullable = false, updatable = false)
    private UUID storeId;

    @Column(name = "reservation_id", nullable = false, updatable = false)
    private UUID reservationId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private CheckoutStatus status;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(schema = "ordering", name = "checkout_items", joinColumns = @JoinColumn(name = "checkout_id"))
    @OrderColumn(name = "position")
    private List<PricedItem> items = new ArrayList<>();

    @Embedded
    private Address address;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "expires_at", nullable = false, updatable = false)
    private Instant expiresAt;

    @Column(name = "ended_at")
    private Instant endedAt;

    private Checkout(UUID accountId, UUID storeId, UUID reservationId, List<PricedItem> items, Address address,
                     Instant now, Instant expiresAt) {
        if (items.isEmpty()) {
            throw new IllegalArgumentException("a checkout needs at least one item");
        }
        if (!expiresAt.isAfter(now)) {
            throw new IllegalArgumentException("expiresAt must be after now");
        }
        this.id = UUID.randomUUID();
        this.accountId = Objects.requireNonNull(accountId, "accountId must not be null");
        this.storeId = Objects.requireNonNull(storeId, "storeId must not be null");
        this.reservationId = Objects.requireNonNull(reservationId, "reservationId must not be null");
        this.status = CheckoutStatus.OPEN;
        this.items = new ArrayList<>(items);
        this.address = Objects.requireNonNull(address, "address must not be null");
        this.createdAt = now;
        this.expiresAt = expiresAt;
    }

    /** An open checkout whose units are held by the reservation until expiresAt. */
    public static Checkout open(UUID accountId, UUID storeId, UUID reservationId, List<PricedItem> items,
                                Address address, Instant now, Instant expiresAt) {
        return new Checkout(accountId, storeId, reservationId, items, address, now, expiresAt);
    }

    public List<PricedItem> getItems() {
        return Collections.unmodifiableList(items);
    }

    public Money total() {
        return PricedItem.total(items);
    }

    public boolean isOpen() {
        return status == CheckoutStatus.OPEN;
    }

    /** The hold has run out at this time, whether or not the inventory's expiry job has ended it yet. */
    public boolean hasRunOut(Instant now) {
        return !now.isBefore(expiresAt);
    }

    public void markOrdered(Instant now) {
        end(CheckoutStatus.ORDERED, now);
    }

    public void markReplaced(Instant now) {
        end(CheckoutStatus.REPLACED, now);
    }

    private void end(CheckoutStatus endStatus, Instant now) {
        if (!isOpen()) {
            throw new IllegalStateException("checkout " + id + " already ended as " + status);
        }
        status = endStatus;
        endedAt = Objects.requireNonNull(now, "now must not be null");
    }
}