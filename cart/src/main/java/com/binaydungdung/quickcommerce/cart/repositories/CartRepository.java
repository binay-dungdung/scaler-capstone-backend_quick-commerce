package com.binaydungdung.quickcommerce.cart.repositories;

import com.binaydungdung.quickcommerce.cart.models.Cart;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface CartRepository extends JpaRepository<Cart, UUID> {

    Optional<Cart> findByAccountId(UUID accountId);

    /**
     * Reads the cart and locks its row until the transaction ends. A second change to the same cart waits here, then
     * reads the first one's result, so neither change is lost.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Cart c where c.accountId = :accountId")
    Optional<Cart> lockByAccountId(@Param("accountId") UUID accountId);

    /** Stores the new cart unless the account already has one, which then stays as it is. */
    default void createIfMissing(Cart cart) {
        insertIfMissing(cart.getId(), cart.getAccountId(), cart.getStoreId(), cart.getCreatedAt());
    }

    /** One statement, so two first items at the same moment never fail on the unique account id. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(nativeQuery = true, value = """
            INSERT INTO cart.carts (id, account_id, store_id, created_at, updated_at)
            VALUES (:id, :accountId, :storeId, :now, :now)
            ON CONFLICT (account_id) DO NOTHING""")
    void insertIfMissing(@Param("id") UUID id, @Param("accountId") UUID accountId, @Param("storeId") UUID storeId,
                         @Param("now") Instant now);

    /** Its items go with it (ON DELETE CASCADE). Returns 0 when the account had no cart. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(nativeQuery = true, value = "DELETE FROM cart.carts WHERE account_id = :accountId")
    int deleteByAccountId(@Param("accountId") UUID accountId);

    /**
     * Deletes up to {@code limit} carts not changed since the cutoff, with their items. Carts that a customer is
     * changing right now are locked, so they are skipped instead of waited on.
     */
    @Transactional
    @Modifying
    @Query(nativeQuery = true, value = """
            DELETE FROM cart.carts WHERE id IN (
                SELECT id FROM cart.carts
                WHERE updated_at < :cutoff
                LIMIT :limit FOR UPDATE SKIP LOCKED)""")
    int deleteNotChangedSince(@Param("cutoff") Instant cutoff, @Param("limit") int limit);
}