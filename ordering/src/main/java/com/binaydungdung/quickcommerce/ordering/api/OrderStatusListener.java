package com.binaydungdung.quickcommerce.ordering.api;

/**
 * Told when an order is placed, with the status it was placed in, and when it moves to a new status. It is called
 * inside the transaction that places or moves the order, after the order row is saved or locked and the move is made,
 * so a listener's own changes are saved with it or not at all. The delivery module starts a delivery here when an
 * order is packed, and ordering writes the order's event to the outbox here.
 */
public interface OrderStatusListener {

    /** order is as it is after the move; its last history entry is the move, or the placing. */
    void orderStatusChanged(OrderDetails order);
}
