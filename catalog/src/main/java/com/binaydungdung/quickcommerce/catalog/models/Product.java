package com.binaydungdung.quickcommerce.catalog.models;

import com.binaydungdung.quickcommerce.shared.domain.money.Money;
import com.binaydungdung.quickcommerce.shared.persistence.NewEntityTracking;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Currency;
import java.util.Objects;
import java.util.UUID;

/**
 * Something customers can buy, such as "Amul Taaza Toned Milk, 500 ml". Every product has the MRP printed on its pack
 * and the price customers pay, which may be lower but never higher. Both are in the same currency. The most a customer
 * may buy in one order stops one customer from emptying a store's stock of a product. A product and its price are the
 * same in every store for now; which stores have it in stock comes with inventory.
 */
@Entity
@Table(schema = "catalog", name = "products")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Product extends NewEntityTracking {

    public static final int MAX_NAME_LENGTH = 150;
    public static final int MAX_BRAND_LENGTH = 100;
    public static final int MAX_DESCRIPTION_LENGTH = 2000;
    public static final int MAX_PACK_SIZE_LENGTH = 50;
    public static final int MAX_PER_ORDER_LIMIT = 50;

    @Id
    private UUID id;

    @Column(nullable = false, length = MAX_NAME_LENGTH)
    private String name;

    @Column(length = MAX_BRAND_LENGTH)
    private String brand;

    @Column(length = MAX_DESCRIPTION_LENGTH)
    private String description;

    @Column(name = "pack_size", nullable = false, length = MAX_PACK_SIZE_LENGTH)
    private String packSize;

    @Column(name = "category_id", nullable = false)
    private UUID categoryId;

    @Column(name = "mrp_amount", nullable = false, precision = 10, scale = 2)
    private BigDecimal mrpAmount;

    @Column(name = "price_amount", nullable = false, precision = 10, scale = 2)
    private BigDecimal priceAmount;

    @Column(nullable = false, length = 3)
    private Currency currency;

    @Column(name = "max_per_order", nullable = false)
    private int maxPerOrder;

    @Column(nullable = false)
    private boolean active;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    /** Starts at 0 and goes up by one with every change, so read copies can tell a newer state from an older one. */
    @Version
    @Column(nullable = false)
    private long version;

    private Product(UUID id, String name, String brand, String description, String packSize, UUID categoryId,
                    Money mrp, Money price, int maxPerOrder, Instant createdAt) {
        this.id = Objects.requireNonNull(id, "id must not be null");
        this.name = Text.require(name, "name", MAX_NAME_LENGTH);
        this.brand = Text.optional(brand, "brand", MAX_BRAND_LENGTH);
        this.description = Text.optional(description, "description", MAX_DESCRIPTION_LENGTH);
        this.packSize = Text.require(packSize, "packSize", MAX_PACK_SIZE_LENGTH);
        this.categoryId = Objects.requireNonNull(categoryId, "categoryId must not be null");
        requireValidPrices(mrp, price);
        this.mrpAmount = mrp.amount();
        this.priceAmount = price.amount();
        this.currency = mrp.currency();
        if (maxPerOrder < 1 || maxPerOrder > MAX_PER_ORDER_LIMIT) {
            throw new IllegalArgumentException(
                    "maxPerOrder must be between 1 and " + MAX_PER_ORDER_LIMIT + ", was " + maxPerOrder);
        }
        this.maxPerOrder = maxPerOrder;
        this.active = true;
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt must not be null");
    }

    public static Product create(String name, String brand, String description, String packSize, Category category,
                                 Money mrp, Money price, int maxPerOrder, Instant now) {
        Objects.requireNonNull(category, "category must not be null");
        return new Product(UUID.randomUUID(), name, brand, description, packSize, category.getId(), mrp, price,
                maxPerOrder, now);
    }

    /** True if the price is higher than the MRP. Both must be in the same currency. */
    public static boolean isAboveMrp(Money price, Money mrp) {
        requireSameCurrency(mrp, price);
        return price.amount().compareTo(mrp.amount()) > 0;
    }

    public Money mrp() {
        return new Money(mrpAmount, currency);
    }

    public Money price() {
        return new Money(priceAmount, currency);
    }

    private static void requireValidPrices(Money mrp, Money price) {
        Objects.requireNonNull(mrp, "mrp must not be null");
        Objects.requireNonNull(price, "price must not be null");
        if (price.amount().signum() == 0) {
            throw new IllegalArgumentException("price must be more than zero");
        }
        if (isAboveMrp(price, mrp)) {
            throw new IllegalArgumentException("price " + price.amount() + " is above the MRP " + mrp.amount());
        }
    }

    private static void requireSameCurrency(Money mrp, Money price) {
        if (!mrp.currency().equals(price.currency())) {
            throw new IllegalArgumentException(
                    "mrp and price must be in one currency, were " + mrp.currency() + " and " + price.currency());
        }
    }
}