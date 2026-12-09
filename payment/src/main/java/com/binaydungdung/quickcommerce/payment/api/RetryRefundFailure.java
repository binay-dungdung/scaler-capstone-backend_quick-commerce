package com.binaydungdung.quickcommerce.payment.api;

public sealed interface RetryRefundFailure {

    record RefundNotFound(RefundId refundId) implements RetryRefundFailure {
    }

    /** Only a FAILED refund is sent again; any other is already on its way or done. */
    record NotFailed(RefundId refundId, RefundStatus status) implements RetryRefundFailure {
    }
}
