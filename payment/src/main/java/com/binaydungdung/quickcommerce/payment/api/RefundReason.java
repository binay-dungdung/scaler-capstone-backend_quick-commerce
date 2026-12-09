package com.binaydungdung.quickcommerce.payment.api;

public enum RefundReason {
    /** The order was cancelled after it was paid. */
    ORDER_CANCELLED,
    /** The gateway captured the money after the payment had expired or was cancelled. */
    PAID_AFTER_END
}
