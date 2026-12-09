package com.binaydungdung.quickcommerce.ordering.repository;

import com.binaydungdung.quickcommerce.ordering.api.OrderStatus;
import com.binaydungdung.quickcommerce.ordering.api.PaymentMethod;
import com.binaydungdung.quickcommerce.ordering.domain.Order;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Slice;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface OrderRepository extends JpaRepository<Order, UUID> {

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

    /** Reads the order and locks its row until the transaction ends, so status changes never overwrite each other. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from Order o where o.id = :id")
    Optional<Order> lockById(@Param("id") UUID id);

    /** Newest first. The id breaks ties, so a page never repeats or skips an order placed at the same moment. */
    Slice<Order> findByAccountIdOrderByPlacedAtDescIdDesc(UUID accountId, Pageable pageable);

    /** Oldest first, the order in which the store works through them. */
    Slice<Order> findByStoreIdAndStatusOrderByPlacedAtAscIdAsc(UUID storeId, OrderStatus status, Pageable pageable);
}