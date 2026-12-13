package com.binaydungdung.quickcommerce.payment.repositories;

import com.binaydungdung.quickcommerce.payment.api.RefundStatus;
import com.binaydungdung.quickcommerce.payment.models.Refund;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RefundRepository extends JpaRepository<Refund, UUID> {

    Optional<Refund> findByPaymentId(UUID paymentId);

    List<Refund> findByPaymentIdIn(Collection<UUID> paymentIds);

    Slice<Refund> findByStatusOrderByFailedAtAscIdAsc(RefundStatus status, Pageable pageable);

    /**
     * Saves the refund unless its payment has one, and returns 1 when it was saved. Two transactions that refund the
     * same payment at the same moment are made one after the other on the unique payment_id; the second gets 0 and
     * its transaction goes on, which a failed INSERT would have ended. No lock is taken on the payment, so a caller
     * that holds its order's row lock cannot deadlock with one that locks the payment first.
     */
    @Modifying(flushAutomatically = true)
    @Query(nativeQuery = true, value = """
            INSERT INTO payment.refunds (id, payment_id, order_id, amount, currency, reason, status, gateway,
                                         gateway_payment_id, round, attempts, next_attempt_at, created_at, updated_at)
            VALUES (:#{#refund.getId()}, :#{#refund.getPaymentId()}, :#{#refund.getOrderId()},
                    :#{#refund.getAmount().amount()}, :#{#refund.getCurrency()}, :#{#refund.getReason().name()},
                    :#{#refund.getStatus().name()}, :#{#refund.getGateway().name()},
                    :#{#refund.getGatewayPaymentId()}, :#{#refund.getRound()}, :#{#refund.getAttempts()},
                    :#{#refund.getNextAttemptAt()}, :#{#refund.getCreatedAt()}, :#{#refund.getUpdatedAt()})
            ON CONFLICT (payment_id) DO NOTHING""")
    int insertIfAbsent(@Param("refund") Refund refund);

    /** Reads the refund and locks its row until the transaction ends. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select r from Refund r where r.id = :id")
    Optional<Refund> lockById(@Param("id") UUID id);

    /**
     * Locks up to {@code limit} refunds the job has to send or ask about, the longest waiting first, and skips rows
     * another instance has locked. Must run in the transaction that claims them.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    @Query(nativeQuery = true, value = """
            SELECT * FROM payment.refunds
            WHERE status IN ('PENDING', 'PROCESSING') AND next_attempt_at <= :now
            ORDER BY next_attempt_at
            LIMIT :limit FOR UPDATE SKIP LOCKED""")
    List<Refund> lockDue(@Param("now") Instant now, @Param("limit") int limit);
}
