package com.binaydungdung.quickcommerce.cart.models;

import com.binaydungdung.quickcommerce.shared.domain.money.Money;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Currency;
import java.util.Objects;

/**
 * One product in a cart. The cart keys its items by product id, so the id is not stored here. Name, pack size and price
 * are copied from the catalog each time the customer sets the item: the price is the one they agreed to, and name and
 * pack size can still be shown if the product is taken out of the catalog later.
 */
@Embeddable
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CartItem {

    @Column(name = "product_name", nullable = false, length = 150)
    private String productName;

    @Column(name = "pack_size", nullable = false, length = 50)
    private String packSize;

    @Column(nullable = false)
    private int quantity;

    @Column(name = "price_amount", nullable = false, precision = 10, scale = 2)
    private BigDecimal priceAmount;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(name = "added_at", nullable = false)
    private Instant addedAt;

    CartItem(String productName, String packSize, int quantity, Money price, Instant addedAt) {
        if (quantity < 1) {
            throw new IllegalArgumentException("quantity must be at least 1, was " + quantity);
        }
        this.productName = Objects.requireNonNull(productName, "productName must not be null");
        this.packSize = Objects.requireNonNull(packSize, "packSize must not be null");
        this.quantity = quantity;
        this.priceAmount = price.amount();
        this.currency = price.currency().getCurrencyCode();
        this.addedAt = Objects.requireNonNull(addedAt, "addedAt must not be null");
    }

    public Money getPrice() {
        return new Money(priceAmount, Currency.getInstance(currency));
    }
}