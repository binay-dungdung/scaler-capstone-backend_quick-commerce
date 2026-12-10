package com.binaydungdung.quickcommerce.delivery.repository;

import com.binaydungdung.quickcommerce.delivery.api.RiderStatus;
import com.binaydungdung.quickcommerce.delivery.domain.Rider;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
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

    /** The earliest added first; the account id breaks ties. */
    List<Rider> findByStoreIdOrderByAddedAtAscAccountIdAsc(UUID storeId);

    /** Moves the rider to the status unless they have it; returns 1 when the status changed. */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update Rider r set r.status = :status, r.statusChangedAt = :now
            where r.accountId = :accountId and r.status <> :status""")
    int changeStatus(@Param("accountId") UUID accountId, @Param("status") RiderStatus status,
                     @Param("now") Instant now);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from Rider r where r.storeId = :storeId and r.accountId = :accountId")
    int deleteByStoreIdAndAccountId(@Param("storeId") UUID storeId, @Param("accountId") UUID accountId);

    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from Rider r where r.accountId = :accountId")
    int deleteByAccountId(@Param("accountId") UUID accountId);
}
