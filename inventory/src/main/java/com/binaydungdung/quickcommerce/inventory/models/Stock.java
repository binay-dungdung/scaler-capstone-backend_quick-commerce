package com.binaydungdung.quickcommerce.inventory.models;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/**
 * One store's stock of one product. Rows are created and changed only by the guarded statements in StockRepository,
 * never by loading a row, changing it in Java and saving it back: two checkouts doing that at the same moment would
 * both see the same available count and both succeed, selling one unit twice. That is why this entity has no methods
 * that change it.
 */
@Entity
@Table(schema = "inventory", name = "stock")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Stock {

    @Id
    private UUID id;

    @Column(name = "store_id", nullable = false, updatable = false)
    private UUID storeId;

    @Column(name = "product_id", nullable = false, updatable = false)
    private UUID productId;

    @Column(name = "on_hand", nullable = false)
    private int onHand;

    @Column(nullable = false)
    private int reserved;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /** Goes up by one with every change; set by StockRepository's statements, not by JPA. */
    @Column(nullable = false)
    private long version;

    public int available() {
        return onHand - reserved;
    }
}