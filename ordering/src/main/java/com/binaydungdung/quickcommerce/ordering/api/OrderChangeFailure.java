package com.binaydungdung.quickcommerce.ordering.api;

public sealed interface OrderChangeFailure {

    record OrderNotFound(OrderId orderId) implements OrderChangeFailure {
    }

    /** The order cannot move from its status to the one asked for. */
    record NotAllowed(OrderId orderId, OrderStatus from, OrderStatus to) implements OrderChangeFailure {
    }
}