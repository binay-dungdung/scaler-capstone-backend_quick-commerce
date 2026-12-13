package com.binaydungdung.quickcommerce.payment.api;

import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;

import java.util.Optional;

/**
 * Refunds for the people who look after them. Refunds are started by {@link PaymentService#refundPayment} and by the
 * payment module itself, and the refund job sends them to the gateway; nothing here calls a gateway.
 */
public interface RefundService {

    Optional<RefundDetails> findRefund(RefundId refundId);

    /** The FAILED refunds, the one that failed longest ago first. */
    RefundPage listFailed(int page, int size);

    /**
     * Sends a FAILED refund again, as a new refund at the gateway: the job picks it up on its next run. Use it once the
     * reason it failed is fixed, such as money added to the gateway balance.
     */
    Result<RefundDetails, RetryRefundFailure> retryRefund(RefundId refundId);
}
