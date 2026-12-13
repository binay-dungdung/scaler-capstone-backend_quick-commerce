package com.binaydungdung.quickcommerce.cart.models;

import com.binaydungdung.quickcommerce.shared.domain.money.Money;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.MapKeyColumn;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * One customer's cart. A new cart is stored only through CartRepository.createIfMissing, so two first items added at
 * the same moment from two devices end up in one cart. It is changed only after CartRepository.lockByAccountId has
 * locked the row, so changes from two devices are made one after the other and neither is lost.
 */
@Entity
@Table(schema = "cart", name = "carts")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Cart {

    public static final int MAX_ITEMS = 50;

    @Id
    private UUID id;

    @Column(name = "account_id", nullable = false, updatable = false)
    private UUID accountId;

    @Column(name = "store_id", nullable = false)
    private UUID storeId;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(schema = "cart", name = "cart_items", joinColumns = @JoinColumn(name = "cart_id"))
    @MapKeyColumn(name = "product_id")
    private Map<UUID, CartItem> items = new HashMap<>();

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    private Cart(UUID accountId, UUID storeId, Instant now) {
        this.id = UUID.randomUUID();
        this.accountId = Objects.requireNonNull(accountId, "accountId must not be null");
        this.storeId = Objects.requireNonNull(storeId, "storeId must not be null");
        this.createdAt = Objects.requireNonNull(now, "now must not be null");
        this.updatedAt = now;
    }

    /** An empty cart for the store. */
    public static Cart start(UUID accountId, UUID storeId, Instant now) {
        return new Cart(accountId, storeId, now);
    }

    public Map<UUID, CartItem> getItems() {
        return Collections.unmodifiableMap(items);
    }

    /** False when the product is new to the cart and the cart already has MAX_ITEMS products. */
    public boolean hasRoomFor(UUID productId) {
        return items.containsKey(productId) || items.size() < MAX_ITEMS;
    }

    /** Items stay: prices are the same in every store, and reading the cart shows what the new store has. */
    public void moveTo(UUID newStoreId, Instant now) {
        if (!storeId.equals(newStoreId)) {
            storeId = Objects.requireNonNull(newStoreId, "newStoreId must not be null");
            updatedAt = now;
        }
    }

    /** Sets the quantity and takes today's name, pack size and price. An item keeps its place in the cart. */
    public void setItem(UUID productId, String productName, String packSize, int quantity, Money price, Instant now) {
        if (!hasRoomFor(productId)) {
            throw new IllegalStateException("cart " + id + " already has " + MAX_ITEMS + " products");
        }
        CartItem existing = items.get(productId);
        Instant addedAt = existing == null ? now : existing.getAddedAt();
        items.put(productId, new CartItem(productName, packSize, quantity, price, addedAt));
        updatedAt = now;
    }

    /** Returns false when the product was not in the cart. */
    public boolean removeItem(UUID productId, Instant now) {
        if (items.remove(productId) == null) {
            return false;
        }
        updatedAt = now;
        return true;
    }
}