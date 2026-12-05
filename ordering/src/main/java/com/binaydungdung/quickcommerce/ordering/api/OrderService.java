package com.binaydungdung.quickcommerce.ordering.api;

import com.binaydungdung.quickcommerce.catalog.api.Paging;
import com.binaydungdung.quickcommerce.identity.api.AccountId;
import com.binaydungdung.quickcommerce.shareddomain.outcome.Result;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;

import java.util.Optional;

/**
 * Orders placed from checkouts, and their way to the customer. Customers see and cancel only their own orders; the
 * store moves an order forward. An order's held units leave the store's stock when it is packed and go back when it is
 * cancelled.
 */
public interface OrderService {

    /** Turns the checkout into a CONFIRMED order and empties the customer's cart. */
    Result<PlacedOrder, PlaceOrderFailure> placeOrder(PlaceOrderCommand command);

    /** Empty when the customer has no order with this id. */
    Optional<OrderDetails> findOrder(AccountId accountId, OrderId orderId);

    /** The customer's orders, newest first. */
    OrderPage listOrders(AccountId accountId, Paging paging);

    /**
     * Cancels the order if the store has not started picking it. Cancelling a cancelled order changes nothing; an
     * order of another customer is not found.
     */
    Result<OrderDetails, OrderChangeFailure> cancelOrder(AccountId accountId, OrderId orderId);

    /** The store's orders with the status, oldest first, so the store works through them in order. */
    OrderPage listStoreOrders(StoreId storeId, OrderStatus status, Paging paging);

    /** Moves the order to the status, for the store. Moving it to the status it already has changes nothing. */
    Result<OrderDetails, OrderChangeFailure> changeStatus(OrderId orderId, OrderStatus status);
}