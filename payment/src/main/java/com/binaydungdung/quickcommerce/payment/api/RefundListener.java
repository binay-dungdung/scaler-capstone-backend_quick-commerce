package com.binaydungdung.quickcommerce.payment.api;

/**
 * Told when the gateway says a refund's money reached the customer. It is called inside the transaction that marks
 * the refund REFUNDED, after the refund's row is locked, so a listener's own changes are saved with it or not at all.
 * A refund that failed after it was refunded and is sent again can be told about a second time. Ordering emails the
 * customer here.
 */
public interface RefundListener {

    void refundReachedCustomer(RefundDetails refund);
}
