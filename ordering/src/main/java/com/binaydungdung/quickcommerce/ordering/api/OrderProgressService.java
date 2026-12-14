package com.binaydungdung.quickcommerce.ordering.api;

import java.util.Optional;

/**
 * Reads where an order is, and nothing else, so a server that only shows live updates, such as the tracking server,
 * can answer it with the orders table alone, without the payment, inventory and cart parts the rest of ordering needs.
 */
public interface OrderProgressService {

    /** Empty when there is no order with this id. */
    Optional<OrderProgress> findProgress(OrderId orderId);
}
