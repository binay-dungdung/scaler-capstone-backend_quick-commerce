package com.binaydungdung.quickcommerce.ordering.api;

import com.binaydungdung.quickcommerce.catalog.api.Paging;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;

import java.util.Optional;

/**
 * Orders placed from checkouts, and their way to the customer. Customers see and cancel only their own orders; the
 * store moves an order forward. An order's held units leave the store's stock when it is packed and go back when it is
 * cancelled. An order paid online waits in PAYMENT_PENDING until the payment module says how its payment ended.
 */
public interface OrderService {

    /**
     * Turns the checkout into an order and empties the customer's cart. Cash on delivery is CONFIRMED at once. An
     * online order is PAYMENT_PENDING, saved together with its payment, and then its gateway order is opened; when no
     * gateway can be reached the order is still placed, and placing it again or startPayment tries the gateways again.
     * Calls a gateway, so call it outside a transaction.
     */
    Result<PlacedOrder, PlaceOrderFailure> placeOrder(PlaceOrderCommand command);

    /**
     * Opens the gateway order of the customer's PAYMENT_PENDING order, or returns the one it has, so the app can show
     * the gateway's checkout screen again. Calls a gateway, so call it outside a transaction.
     */
    Result<OrderDetails, OrderPaymentFailure> startPayment(AccountId accountId, OrderId orderId);

    /** Empty when the customer has no order with this id. */
    Optional<OrderDetails> findOrder(AccountId accountId, OrderId orderId);

    /** Any customer's order, for the rider who carries it; empty when there is no order with this id. */
    Optional<OrderDetails> findOrder(OrderId orderId);

    /** The customer's orders, newest first. */
    OrderPage listOrders(AccountId accountId, Paging paging);

    /**
     * Cancels the order if the store has not started picking it. An unpaid online order's payment is cancelled with
     * it, and a capture that comes later is refunded; a paid one is refunded in the cancel's transaction. Cancelling a
     * cancelled order changes nothing; an order of another customer is not found.
     */
    Result<OrderDetails, OrderChangeFailure> cancelOrder(AccountId accountId, OrderId orderId);

    /** The account that placed the order; empty when there is no order with this id. */
    Optional<AccountId> findCustomer(OrderId orderId);

    /** The store the order is from; empty when there is no order with this id. An order never changes store. */
    Optional<StoreId> findOrderStore(OrderId orderId);

    /** How many of the store's orders it still has to pack or hand to a rider: CONFIRMED, PICKING and PACKED. */
    long countOpenOrders(StoreId storeId);

    /** The store's orders with the status, oldest first, so the store works through them in order. */
    OrderPage listStoreOrders(StoreId storeId, OrderStatus status, Paging paging);

    /**
     * Moves the order to the status, for the store. Moving it to the status it already has changes nothing. An order
     * waiting for its payment cannot be moved by the store: only its payment confirms or cancels it. Once an order is
     * packed, only its rider moves it on, so the store cannot move it to OUT_FOR_DELIVERY or DELIVERED. Cancelling a
     * paid online order refunds its payment. changedBy is the store operator or platform admin, kept in the order's
     * history.
     */
    Result<OrderDetails, OrderChangeFailure> changeStatus(OrderId orderId, OrderStatus status, AccountId changedBy);

    /**
     * Moves a packed order to OUT_FOR_DELIVERY, or one out for delivery to DELIVERED, for the rider carrying it. Moving
     * it to the status it already has changes nothing. The caller has checked that the rider carries the order;
     * riderId is kept in the order's history.
     */
    Result<OrderDetails, OrderChangeFailure> changeStatusForRider(OrderId orderId, OrderStatus status,
                                                                  AccountId riderId);
}
