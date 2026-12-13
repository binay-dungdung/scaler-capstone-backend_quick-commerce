package com.binaydungdung.quickcommerce.ordering.repositories;

import com.binaydungdung.quickcommerce.ordering.models.Checkout;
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

public interface CheckoutRepository extends JpaRepository<Checkout, UUID> {

    /**
     * Reads the account's open checkout and locks its row until the transaction ends, so a new checkout and placing
     * the order from the old one are made one after the other.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select c from Checkout c where c.accountId = :accountId
            and c.status = com.binaydungdung.quickcommerce.ordering.models.CheckoutStatus.OPEN""")
    Optional<Checkout> lockOpenByAccountId(@Param("accountId") UUID accountId);

    /** Reads the account's checkout and locks its row, so it becomes an order only once. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Checkout c where c.id = :id and c.accountId = :accountId")
    Optional<Checkout> lockByIdAndAccountId(@Param("id") UUID id, @Param("accountId") UUID accountId);

    /** Like OrderRepository.eraseAddresses, for the account's checkouts. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(nativeQuery = true, value = """
            UPDATE ordering.checkouts
            SET address_text = :text, latitude = round(latitude::numeric, 2), longitude = round(longitude::numeric, 2)
            WHERE account_id = :accountId""")
    int eraseAddresses(@Param("accountId") UUID accountId, @Param("text") String text);

    /**
     * Deletes up to {@code limit} checkouts created before the cutoff, with their items. Checkouts that a request is
     * working on are locked, so they are skipped instead of waited on.
     */
    @Transactional
    @Modifying
    @Query(nativeQuery = true, value = """
            DELETE FROM ordering.checkouts WHERE id IN (
                SELECT id FROM ordering.checkouts
                WHERE created_at < :cutoff
                LIMIT :limit FOR UPDATE SKIP LOCKED)""")
    int deleteCreatedBefore(@Param("cutoff") Instant cutoff, @Param("limit") int limit);
}