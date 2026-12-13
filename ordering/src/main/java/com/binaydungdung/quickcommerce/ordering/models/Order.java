package com.binaydungdung.quickcommerce.ordering.models;

import com.binaydungdung.quickcommerce.ordering.api.OrderStatus;
import com.binaydungdung.quickcommerce.ordering.api.PaymentMethod;
import com.binaydungdung.quickcommerce.ordering.api.StatusChangeSource;
import com.binaydungdung.quickcommerce.shared.domain.money.Money;
import com.binaydungdung.quickcommerce.shared.persistence.NewEntityTracking;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.BatchSize;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * An order placed from a checkout. It keeps the checkout's items, prices and address, and the same inventory
 * reservation, which now holds the units until they are picked. An order paid online starts PAYMENT_PENDING and is
 * confirmed or cancelled by its payment; one paid on delivery starts CONFIRMED. It is changed only after
 * OrderRepository.lockById has locked its row, so two status changes at the same moment are made one after the other
 * and the status only moves forward. Items and history are read in batches, so a page of orders costs three queries,
 * not one per order.
 */
@Entity
@Table(schema = "ordering", name = "orders")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Order extends NewEntityTracking {

    private static final Map<OrderStatus, Set<OrderStatus>> NEXT = new EnumMap<>(Map.of(
            OrderStatus.PAYMENT_PENDING, EnumSet.of(OrderStatus.CONFIRMED, OrderStatus.CANCELLED),
            OrderStatus.CONFIRMED, EnumSet.of(OrderStatus.PICKING, OrderStatus.CANCELLED),
            OrderStatus.PICKING, EnumSet.of(OrderStatus.PACKED, OrderStatus.CANCELLED),
            OrderStatus.PACKED, EnumSet.of(OrderStatus.OUT_FOR_DELIVERY),
            OrderStatus.OUT_FOR_DELIVERY, EnumSet.of(OrderStatus.DELIVERED)));

    @Id
    private UUID id;

    @Column(name = "account_id", nullable = false, updatable = false)
    private UUID accountId;

    @Column(name = "store_id", nullable = false, updatable = false)
    private UUID storeId;

    @Column(name = "checkout_id", nullable = false, updatable = false)
    private UUID checkoutId;

    @Column(name = "reservation_id", nullable = false, updatable = false)
    private UUID reservationId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private OrderStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_method", nullable = false, updatable = false, length = 20)
    private PaymentMethod paymentMethod;

    @ElementCollection
    @CollectionTable(schema = "ordering", name = "order_items", joinColumns = @JoinColumn(name = "order_id"))
    @OrderColumn(name = "position")
    @BatchSize(size = 50)
    private List<PricedItem> items = new ArrayList<>();

    @Embedded
    private Address address;

    @ElementCollection
    @CollectionTable(schema = "ordering", name = "order_status_changes",
            joinColumns = @JoinColumn(name = "order_id"))
    @OrderColumn(name = "position")
    @BatchSize(size = 50)
    private List<StatusChange> history = new ArrayList<>();

    @Column(name = "placed_at", nullable = false, updatable = false)
    private Instant placedAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** When the order should arrive; set once, when it is confirmed. */
    @Column(name = "promised_by")
    private Instant promisedBy;

    private Order(Checkout checkout, PaymentMethod paymentMethod, Instant now) {
        this.id = UUID.randomUUID();
        this.accountId = checkout.getAccountId();
        this.storeId = checkout.getStoreId();
        this.checkoutId = checkout.getId();
        this.reservationId = checkout.getReservationId();
        this.paymentMethod = Objects.requireNonNull(paymentMethod, "paymentMethod must not be null");
        this.status = paymentMethod == PaymentMethod.ONLINE ? OrderStatus.PAYMENT_PENDING : OrderStatus.CONFIRMED;
        this.items = new ArrayList<>(checkout.getItems().stream().map(PricedItem::copy).toList());
        this.address = new Address(checkout.getAddress().toDeliveryAddress());
        this.history = new ArrayList<>(List.of(new StatusChange(status, now, StatusChangeSource.CUSTOMER,
                accountId)));
        this.placedAt = Objects.requireNonNull(now, "now must not be null");
        this.updatedAt = now;
    }

    /**
     * An order with the checkout's items, prices, address and reservation: PAYMENT_PENDING when it is paid online,
     * CONFIRMED when it is paid on delivery.
     */
    public static Order place(Checkout checkout, PaymentMethod paymentMethod, Instant now) {
        return new Order(checkout, paymentMethod, now);
    }

    public List<PricedItem> getItems() {
        return Collections.unmodifiableList(items);
    }

    public List<StatusChange> getHistory() {
        return Collections.unmodifiableList(history);
    }

    public Money total() {
        return PricedItem.total(items);
    }

    public void promiseBy(Instant by) {
        if (promisedBy != null) {
            throw new IllegalStateException("order " + id + " was already promised by " + promisedBy);
        }
        promisedBy = Objects.requireNonNull(by, "by must not be null");
    }

    public boolean isPaidOnline() {
        return paymentMethod == PaymentMethod.ONLINE;
    }

    /** False for a step backwards, a skipped step, or any change after DELIVERED or CANCELLED. */
    public boolean canMoveTo(OrderStatus next) {
        return NEXT.getOrDefault(status, Set.of()).contains(next);
    }

    /** changedBy is the customer's, the store staff's or the rider's account, and null when source is PAYMENT. */
    public void moveTo(OrderStatus next, Instant now, StatusChangeSource source, UUID changedBy) {
        if (!canMoveTo(next)) {
            throw new IllegalStateException("order " + id + " cannot move from " + status + " to " + next);
        }
        StatusChange change = new StatusChange(next, now, source, changedBy);
        status = next;
        history.add(change);
        updatedAt = now;
    }
}