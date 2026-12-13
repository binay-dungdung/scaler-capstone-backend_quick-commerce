package com.binaydungdung.quickcommerce.ordering.repositories;

import com.binaydungdung.quickcommerce.ordering.api.OrderStatus;
import com.binaydungdung.quickcommerce.ordering.api.PaymentMethod;
import com.binaydungdung.quickcommerce.ordering.models.Order;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface OrderRepository extends JpaRepository<Order, UUID> {

    /**
     * How many CONFIRMED orders were confirmed at or before stuckBefore, and when the oldest CONFIRMED order was
     * confirmed. The partial index on CONFIRMED orders holds only the rows this reads.
     */
    @Query("""
            select coalesce(sum(case when o.updatedAt <= :stuckBefore then 1 else 0 end), 0) as stuck,
                   min(o.updatedAt) as oldestConfirmedAt
            from Order o where o.status = com.binaydungdung.quickcommerce.ordering.api.OrderStatus.CONFIRMED""")
    ConfirmedOrders findConfirmed(@Param("stuckBefore") Instant stuckBefore);

    /** The CONFIRMED orders confirmed at or before stuckBefore, the longest waiting first. */
    @Query("""
            select o.id as id, o.storeId as storeId, o.updatedAt as confirmedAt
            from Order o
            where o.status = com.binaydungdung.quickcommerce.ordering.api.OrderStatus.CONFIRMED
              and o.updatedAt <= :stuckBefore
            order by o.updatedAt, o.id""")
    List<StuckOrder> findStuck(@Param("stuckBefore") Instant stuckBefore, Pageable pageable);

    interface ConfirmedOrders {

        long getStuck();

        /** Null when no order is CONFIRMED. */
        Instant getOldestConfirmedAt();
    }

    interface StuckOrder {

        UUID getId();

        UUID getStoreId();

        Instant getConfirmedAt();
    }

    Optional<Order> findByCheckoutIdAndAccountId(UUID checkoutId, UUID accountId);

    Optional<Order> findByIdAndAccountId(UUID id, UUID accountId);

    /**
     * How the account's order is paid, read without loading the order: an order read here would stay in the
     * persistence context with the status it had before a later lockById waited for another transaction.
     */
    @Query("select o.paymentMethod from Order o where o.id = :id and o.accountId = :accountId")
    Optional<PaymentMethod> findPaymentMethod(@Param("id") UUID id, @Param("accountId") UUID accountId);

    /** The store of the order, read without loading the order, for the same reason as findPaymentMethod. */
    @Query("select o.storeId from Order o where o.id = :id")
    Optional<UUID> findStoreId(@Param("id") UUID id);

    @Query("select o.accountId from Order o where o.id = :id")
    Optional<UUID> findAccountId(@Param("id") UUID id);

    @Query("""
            select count(o) from Order o
            where o.storeId = :storeId
              and o.status in (com.binaydungdung.quickcommerce.ordering.api.OrderStatus.CONFIRMED,
                               com.binaydungdung.quickcommerce.ordering.api.OrderStatus.PICKING,
                               com.binaydungdung.quickcommerce.ordering.api.OrderStatus.PACKED)""")
    long countOpenOrders(@Param("storeId") UUID storeId);

    /** Reads the order and locks its row until the transaction ends, so status changes never overwrite each other. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from Order o where o.id = :id")
    Optional<Order> lockById(@Param("id") UUID id);

    /** Newest first. The id breaks ties, so a page never repeats or skips an order placed at the same moment. */
    Slice<Order> findByAccountIdOrderByPlacedAtDescIdDesc(UUID accountId, Pageable pageable);

    /** Oldest first, the order in which the store works through them. */
    Slice<Order> findByStoreIdAndStatusOrderByPlacedAtAscIdAsc(UUID storeId, OrderStatus status, Pageable pageable);

    /** True while the customer has an order that is neither delivered nor cancelled. */
    @Query("""
            select count(o) > 0 from Order o
            where o.accountId = :accountId
              and o.status not in (com.binaydungdung.quickcommerce.ordering.api.OrderStatus.DELIVERED,
                                   com.binaydungdung.quickcommerce.ordering.api.OrderStatus.CANCELLED)""")
    boolean hasOpenOrders(@Param("accountId") UUID accountId);

    /**
     * Replaces the delivery address of every order of the account with the text given, and rounds its location to two
     * decimal places, about a kilometre, so the order still counts towards the area it went to but no longer leads to
     * a home.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query(nativeQuery = true, value = """
            UPDATE ordering.orders
            SET address_text = :text, latitude = round(latitude::numeric, 2), longitude = round(longitude::numeric, 2)
            WHERE account_id = :accountId""")
    int eraseAddresses(@Param("accountId") UUID accountId, @Param("text") String text);
}