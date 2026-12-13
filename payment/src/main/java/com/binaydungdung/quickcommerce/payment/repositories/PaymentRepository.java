package com.binaydungdung.quickcommerce.payment.repositories;

import com.binaydungdung.quickcommerce.payment.api.GatewayName;
import com.binaydungdung.quickcommerce.payment.models.Payment;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PaymentRepository extends JpaRepository<Payment, UUID> {

    Optional<Payment> findByOrderId(UUID orderId);

    List<Payment> findByOrderIdIn(Collection<UUID> orderIds);

    /**
     * Records that a gateway is about to be asked to open an order for the payment, and returns 1 only to the first
     * caller ever. Two calls at the same moment are made one after the other on the row, so exactly one gets 1.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(nativeQuery = true, value = """
            UPDATE payment.payments SET first_gateway_call_at = :now
            WHERE id = :id AND first_gateway_call_at IS NULL""")
    int markFirstGatewayCall(@Param("id") UUID id, @Param("now") Instant now);

    /** Reads the payment and locks its row until the transaction ends. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Payment p where p.id = :id")
    Optional<Payment> lockById(@Param("id") UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Payment p where p.orderId = :orderId")
    Optional<Payment> lockByOrderId(@Param("orderId") UUID orderId);

    /** Gateway order ids are unique only within one gateway. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Payment p where p.gateway = :gateway and p.gatewayOrderId = :gatewayOrderId")
    Optional<Payment> lockByGatewayOrderId(@Param("gateway") GatewayName gateway,
                                           @Param("gatewayOrderId") String gatewayOrderId);

    /** Pending payments whose time to pay ran out and that come after {@code after}, the longest run out first. */
    @Query(nativeQuery = true, value = """
            SELECT id, expires_at FROM payment.payments
            WHERE status = 'PENDING' AND expires_at <= :now
              AND (expires_at, id) > (:afterExpiresAt, :afterId)
            ORDER BY expires_at, id
            LIMIT :limit""")
    List<RunOutPayment> findRunOut(@Param("now") Instant now, @Param("afterExpiresAt") Instant afterExpiresAt,
                                   @Param("afterId") UUID afterId, @Param("limit") int limit);

    /**
     * Ended, unpaid payments whose gateway order is still open, that ended after endedAfter and come after
     * (afterEndedAt, afterId), the longest ended first.
     */
    @Query(nativeQuery = true, value = """
            SELECT id, ended_at, gateway, gateway_order_id FROM payment.payments
            WHERE status IN ('EXPIRED', 'CANCELLED') AND gateway_order_id IS NOT NULL AND paid_at IS NULL
              AND gateway_order_closed_at IS NULL AND ended_at > :endedAfter
              AND (ended_at, id) > (:afterEndedAt, :afterId)
            ORDER BY ended_at, id
            LIMIT :limit""")
    List<EndedPayment> findOrdersToClose(@Param("endedAfter") Instant endedAfter,
                                         @Param("afterEndedAt") Instant afterEndedAt, @Param("afterId") UUID afterId,
                                         @Param("limit") int limit);

    @Modifying
    @Query(nativeQuery = true, value = """
            UPDATE payment.payments SET gateway_order_closed_at = :now
            WHERE id = :id AND gateway_order_closed_at IS NULL""")
    int markGatewayOrderClosed(@Param("id") UUID id, @Param("now") Instant now);

    /**
     * Remembers a gateway's webhook event and returns 1, or returns 0 when it was already there. A second delivery of
     * the same event at the same moment waits here until the first one's transaction ends, then gets 0.
     */
    @Modifying
    @Query(nativeQuery = true, value = """
            INSERT INTO payment.gateway_events (gateway, event_id, event_type, received_at)
            VALUES (:gateway, :eventId, :eventType, :receivedAt)
            ON CONFLICT (gateway, event_id) DO NOTHING""")
    int recordEvent(@Param("gateway") String gateway, @Param("eventId") String eventId,
                    @Param("eventType") String eventType, @Param("receivedAt") Instant receivedAt);

    /**
     * Deletes up to {@code limit} webhook events received before the cutoff. Events a webhook is recording are locked,
     * so they are skipped instead of waited on.
     */
    @Modifying
    @Query(nativeQuery = true, value = """
            DELETE FROM payment.gateway_events WHERE (gateway, event_id) IN (
                SELECT gateway, event_id FROM payment.gateway_events
                WHERE received_at < :cutoff
                LIMIT :limit FOR UPDATE SKIP LOCKED)""")
    int deleteEventsReceivedBefore(@Param("cutoff") Instant cutoff, @Param("limit") int limit);
}