package com.binaydungdung.quickcommerce.delivery.repositories;

import com.binaydungdung.quickcommerce.delivery.api.RiderStatus;
import com.binaydungdung.quickcommerce.delivery.models.Rider;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RiderRepository extends JpaRepository<Rider, UUID> {

    /**
     * Adds the rider OFF_DUTY unless the account is a rider already, at this store or another; returns 1 when added.
     * Two adds at the same moment both succeed and the second changes nothing.
     */
    @Modifying
    @Query(nativeQuery = true, value = """
            INSERT INTO delivery.riders (account_id, store_id, status, status_changed_at, added_by, added_at)
            VALUES (:accountId, :storeId, 'OFF_DUTY', :now, :addedBy, :now)
            ON CONFLICT (account_id) DO NOTHING""")
    int insertIfAbsent(@Param("accountId") UUID accountId, @Param("storeId") UUID storeId,
                       @Param("addedBy") UUID addedBy, @Param("now") Instant now);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from Rider r where r.accountId = :accountId")
    Optional<Rider> lockById(@Param("accountId") UUID accountId);

    /** The earliest added first; the account id breaks ties. */
    List<Rider> findByStoreIdOrderByAddedAtAscAccountIdAsc(UUID storeId);

    long countByStoreIdAndStatusIn(UUID storeId, Collection<RiderStatus> statuses);

    /** Moves the rider from one status to another; returns 1 when they had the first. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update Rider r set r.status = :to, r.statusChangedAt = :now
            where r.accountId = :accountId and r.status = :from""")
    int changeStatus(@Param("accountId") UUID accountId, @Param("from") RiderStatus from,
                     @Param("to") RiderStatus to, @Param("now") Instant now);

    /** The store's AVAILABLE rider who has waited longest, locked; one another transaction holds is skipped. */
    @Query(nativeQuery = true, value = """
            SELECT * FROM delivery.riders
            WHERE store_id = :storeId AND status = 'AVAILABLE'
            ORDER BY status_changed_at, account_id
            LIMIT 1
            FOR UPDATE SKIP LOCKED""")
    Optional<Rider> lockLongestAvailable(@Param("storeId") UUID storeId);

    /**
     * Keeps the point unless a newer one is already kept, so points that arrive late or twice change nothing. It runs in
     * its own short transaction when the caller has none, as the location stream's consumer does.
     */
    @Transactional
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update Rider r set r.lastLatitude = :latitude, r.lastLongitude = :longitude, r.locatedAt = :at
            where r.accountId = :accountId and (r.locatedAt is null or r.locatedAt <= :at)""")
    int recordLocation(@Param("accountId") UUID accountId, @Param("latitude") double latitude,
                       @Param("longitude") double longitude, @Param("at") Instant at);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from Rider r where r.storeId = :storeId and r.accountId = :accountId")
    int deleteByStoreIdAndAccountId(@Param("storeId") UUID storeId, @Param("accountId") UUID accountId);
}
