package com.binaydungdung.quickcommerce.ordering.api;

/**
 * Told when an order moves to a new status. It is called inside the transaction that moves the order, after the
 * order row is locked and the move is made, so a listener's own changes are saved with it or not at all. The delivery
 * module starts a delivery here when an order is packed.
 */
public interface OrderStatusListener {

    /** order is as it is after the move; its last history entry is the move. */
    void orderStatusChanged(OrderDetails order);
}
