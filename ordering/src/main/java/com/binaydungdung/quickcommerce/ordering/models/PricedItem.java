package com.binaydungdung.quickcommerce.ordering.models;

import com.binaydungdung.quickcommerce.shared.domain.money.Money;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.Currency;
import java.util.Objects;
import java.util.UUID;

/**
 * One product of a checkout or an order, with the name, pack size and price it had at checkout. They are copied, so
 * the order still shows what the customer bought after the catalog changes.
 */
@Embeddable
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class PricedItem {

    @Column(name = "product_id", nullable = false)
    private UUID productId;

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

    public PricedItem(UUID productId, String productName, String packSize, int quantity, Money price) {
        if (quantity < 1) {
            throw new IllegalArgumentException("quantity must be at least 1, was " + quantity);
        }
        this.productId = Objects.requireNonNull(productId, "productId must not be null");
        this.productName = Objects.requireNonNull(productName, "productName must not be null");
        this.packSize = Objects.requireNonNull(packSize, "packSize must not be null");
        this.quantity = quantity;
        this.priceAmount = price.amount();
        this.currency = price.currency().getCurrencyCode();
    }

    /** A copy for another checkout or order: an embedded value belongs to one entity only. */
    PricedItem copy() {
        return new PricedItem(productId, productName, packSize, quantity, getPrice());
    }

    public Money getPrice() {
        return new Money(priceAmount, Currency.getInstance(currency));
    }

    public Money lineTotal() {
        return getPrice().multiply(quantity);
    }

    /** Adds up the line totals. Every item of a checkout has the same currency. */
    static Money total(Iterable<PricedItem> items) {
        Money total = null;
        for (PricedItem item : items) {
            total = total == null ? item.lineTotal() : total.add(item.lineTotal());
        }
        if (total == null) {
            throw new IllegalStateException("there are no items to add up");
        }
        return total;
    }
}