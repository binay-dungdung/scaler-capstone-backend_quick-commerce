package com.binaydungdung.quickcommerce.ordering.api;

/** Why the payment of an order could not be opened at a gateway. */
public sealed interface OrderPaymentFailure {

    record OrderNotFound(OrderId orderId) implements OrderPaymentFailure {
    }

    /** The order is paid on delivery, already paid, or cancelled. status is the order's status now. */
    record NotAwaitingPayment(OrderId orderId, OrderStatus status) implements OrderPaymentFailure {
    }

    /**
     * The time to pay ran out. The payment's expiry job soon asks the gateway one last time: the order is confirmed if
     * the gateway did capture the money, and cancelled otherwise.
     */
    record PaymentTimeRanOut(OrderId orderId) implements OrderPaymentFailure {
    }

    /** No payment gateway could be reached. The order keeps waiting for its payment until its time runs out. */
    record GatewayUnavailable(OrderId orderId) implements OrderPaymentFailure {
    }
}
