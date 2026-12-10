package com.binaydungdung.quickcommerce.delivery.api;

import com.binaydungdung.quickcommerce.ordering.api.OrderId;

public sealed interface DeliveryChangeFailure {

    /** The rider was not given this order. */
    record DeliveryNotFound(OrderId orderId) implements DeliveryChangeFailure {
    }

    /** The delivery cannot move from its status to the one asked for, such as delivering before picking up. */
    record NotAllowed(OrderId orderId, DeliveryStatus from, DeliveryStatus to) implements DeliveryChangeFailure {
    }
}
