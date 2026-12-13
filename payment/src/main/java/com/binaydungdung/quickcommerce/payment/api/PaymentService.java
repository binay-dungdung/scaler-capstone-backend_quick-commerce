package com.binaydungdung.quickcommerce.payment.api;

import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Online payments for orders, taken by a payment gateway. The app opens the checkout screen of the payment's gateway
 * with its gatewayOrderId; the gateway tells us the result through its signed webhook, and the expiry job asks the
 * gateway about payments whose webhook never came.
 */
public interface PaymentService {

    /**
     * Saves the order's PENDING payment, or returns the one it already has, without calling a gateway. It runs in the
     * caller's transaction, so an order and its payment are saved together or not at all; startPayment opens the
     * gateway order once that transaction has committed. The time to pay starts now.
     */
    PaymentDetails createPayment(StartPaymentCommand command);

    /**
     * Starts the order's payment, or returns the one it already has. It calls the gateway, so call it outside a
     * transaction: a transaction would keep its locks for as long as the gateway takes to answer.
     */
    Result<PaymentDetails, StartPaymentFailure> startPayment(StartPaymentCommand command);

    Optional<PaymentDetails> findByOrderId(UUID orderId);

    /** The payments of those orders that have one, in no particular order, read in one query. */
    List<PaymentDetails> findByOrderIds(Collection<UUID> orderIds);

    /** Cancels the order's payment if it is not paid yet. Cancelling an ended payment changes nothing. */
    Result<PaymentDetails, CancelPaymentFailure> cancelPayment(UUID orderId);

    /**
     * Refunds the whole of the order's PAID payment, once: a second call returns the refund the first one saved. It
     * runs in the caller's transaction, so the refund is saved with the order's cancellation or not at all, and the
     * refund job sends it to the gateway after that commits. It locks no payment row, so it can be called while holding
     * the order's lock. Money captured after a payment ended is refunded on its own, without this call.
     */
    Result<RefundDetails, RefundPaymentFailure> refundPayment(UUID orderId);

    /**
     * Applies an event from a gateway's webhook once, however many times it arrives. The gateway is the one whose
     * webhook path and signature the event came with: event ids and gateway order ids are only unique within it.
     */
    GatewayEventOutcome recordGatewayEvent(GatewayName gateway, GatewayEvent event);
}