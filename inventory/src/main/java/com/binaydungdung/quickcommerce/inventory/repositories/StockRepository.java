package com.binaydungdung.quickcommerce.inventory.repositories;

import com.binaydungdung.quickcommerce.inventory.models.Stock;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Every change is one UPDATE whose WHERE clause holds the rule, such as "at least this many units are available".
 * Postgres locks the row while it checks and changes it, so a second checkout for the same row waits, then checks
 * again against the new numbers. Each method returns how many rows it changed: 0 means the rule did not hold, or the
 * row does not exist, and nothing changed. A transaction that changes several rows must change them in order of store
 * id and then product id, so two transactions never wait on each other's rows. Every change adds one to the row's
 * version.
 */
public interface StockRepository extends JpaRepository<Stock, UUID> {

    Optional<Stock> findByStoreIdAndProductId(UUID storeId, UUID productId);

    List<Stock> findByStoreIdAndProductIdIn(UUID storeId, Collection<UUID> productIds);

    List<Stock> findByProductIdInOrderByProductIdAscStoreIdAsc(Collection<UUID> productIds);

    /** Creates the row with the units on the first receipt, and adds them to it on every later one. */
    default void receive(UUID storeId, UUID productId, int quantity, Instant now) {
        addOnHand(UUID.randomUUID(), storeId, productId, quantity, now);
    }

    /** Runs as one statement, so two first receipts at the same moment both count and neither fails. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(nativeQuery = true, value = """
            INSERT INTO inventory.stock (id, store_id, product_id, on_hand, reserved, updated_at, version)
            VALUES (:id, :storeId, :productId, :quantity, 0, :now, 0)
            ON CONFLICT (store_id, product_id) DO UPDATE
            SET on_hand = inventory.stock.on_hand + EXCLUDED.on_hand, updated_at = EXCLUDED.updated_at,
                version = inventory.stock.version + 1""")
    void addOnHand(@Param("id") UUID id, @Param("storeId") UUID storeId, @Param("productId") UUID productId,
                   @Param("quantity") int quantity, @Param("now") Instant now);

    /** Takes units off the shelf only if that many are available. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update Stock s set s.onHand = s.onHand - :quantity, s.updatedAt = :now,
                s.version = s.version + 1
            where s.storeId = :storeId and s.productId = :productId and s.onHand - s.reserved >= :quantity""")
    int writeOff(@Param("storeId") UUID storeId, @Param("productId") UUID productId,
                 @Param("quantity") int quantity, @Param("now") Instant now);

    /** Holds units only if that many are available. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update Stock s set s.reserved = s.reserved + :quantity, s.updatedAt = :now,
                s.version = s.version + 1
            where s.storeId = :storeId and s.productId = :productId and s.onHand - s.reserved >= :quantity""")
    int reserve(@Param("storeId") UUID storeId, @Param("productId") UUID productId,
                @Param("quantity") int quantity, @Param("now") Instant now);

    /** Gives held units back to available. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update Stock s set s.reserved = s.reserved - :quantity, s.updatedAt = :now,
                s.version = s.version + 1
            where s.storeId = :storeId and s.productId = :productId and s.reserved >= :quantity""")
    int release(@Param("storeId") UUID storeId, @Param("productId") UUID productId,
                @Param("quantity") int quantity, @Param("now") Instant now);

    /** Held units leave the store with a picked order. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update Stock s set s.onHand = s.onHand - :quantity, s.reserved = s.reserved - :quantity,
                s.updatedAt = :now,
                s.version = s.version + 1
            where s.storeId = :storeId and s.productId = :productId and s.reserved >= :quantity""")
    int pick(@Param("storeId") UUID storeId, @Param("productId") UUID productId,
             @Param("quantity") int quantity, @Param("now") Instant now);
}