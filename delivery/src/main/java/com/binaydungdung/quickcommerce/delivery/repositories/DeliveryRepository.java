package com.binaydungdung.quickcommerce.delivery.repositories;

import com.binaydungdung.quickcommerce.delivery.models.Delivery;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DeliveryRepository extends JpaRepository<Delivery, UUID> {

    /** Starts the order's delivery, waiting for a rider, unless it has one; returns 1 when started. */
    @Modifying
    @Query(nativeQuery = true, value = """
            INSERT INTO delivery.deliveries (order_id, store_id, customer_id, status, packed_at)
            VALUES (:orderId, :storeId, :customerId, 'WAITING_FOR_RIDER', :now)
            ON CONFLICT (order_id) DO NOTHING""")
    int insertIfAbsent(@Param("orderId") UUID orderId, @Param("storeId") UUID storeId,
                       @Param("customerId") UUID customerId, @Param("now") Instant now);

    /** The delivery of the customer's order; empty when there is none or the order is another customer's. */
    Optional<Delivery> findByOrderIdAndCustomerId(UUID orderId, UUID customerId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from Delivery d where d.orderId = :orderId")
    Optional<Delivery> lockById(@Param("orderId") UUID orderId);

    /** The store's delivery that has waited longest, locked; one another transaction holds is skipped. */
    @Query(nativeQuery = true, value = """
            SELECT * FROM delivery.deliveries
            WHERE store_id = :storeId AND status = 'WAITING_FOR_RIDER'
            ORDER BY packed_at, order_id
            LIMIT 1
            FOR UPDATE SKIP LOCKED""")
    Optional<Delivery> lockLongestWaiting(@Param("storeId") UUID storeId);

    /** The stores with deliveries waiting for a rider. */
    @Query(nativeQuery = true, value = """
            SELECT DISTINCT store_id FROM delivery.deliveries WHERE status = 'WAITING_FOR_RIDER'""")
    List<UUID> findStoresWithWaiting();

    @Query("""
            select d from Delivery d
            where d.riderId = :riderId
              and d.status in (com.binaydungdung.quickcommerce.delivery.api.DeliveryStatus.ASSIGNED,
                               com.binaydungdung.quickcommerce.delivery.api.DeliveryStatus.PICKED_UP)""")
    Optional<Delivery> findActiveByRiderId(@Param("riderId") UUID riderId);

    @Query("""
            select d from Delivery d
            where d.storeId = :storeId
              and d.status <> com.binaydungdung.quickcommerce.delivery.api.DeliveryStatus.DELIVERED
            order by d.packedAt, d.orderId""")
    List<Delivery> findActiveByStoreId(@Param("storeId") UUID storeId);

    /**
     * Gives the rider's order back to the store when they have not picked it up yet; returns 1 when there was one.
     * One they picked up stays theirs: they have it in hand.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("""
            update Delivery d
            set d.status = com.binaydungdung.quickcommerce.delivery.api.DeliveryStatus.WAITING_FOR_RIDER,
                d.riderId = null, d.assignedAt = null
            where d.riderId = :riderId
              and d.status = com.binaydungdung.quickcommerce.delivery.api.DeliveryStatus.ASSIGNED""")
    int unassign(@Param("riderId") UUID riderId);
}
