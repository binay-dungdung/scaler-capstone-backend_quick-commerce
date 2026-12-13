package com.binaydungdung.quickcommerce.payment.gateways;

import com.binaydungdung.quickcommerce.payment.api.GatewayName;
import com.binaydungdung.quickcommerce.payment.api.PaymentId;
import com.binaydungdung.quickcommerce.shared.domain.money.Money;

import java.util.Optional;

/**
 * The calls we make to one payment gateway. Each one goes over the network, so none is made inside a database
 * transaction. Every method except name throws {@link GatewayUnavailableException} when the gateway does not answer
 * in time or answers with an error.
 */
public interface PaymentGateway {

    GatewayName name();

    /**
     * Opens an order at the gateway for the amount, which the customer then pays on the gateway's checkout screen.
     * Our payment id goes with it as the receipt, so the gateway's dashboard shows which payment an order is for.
     */
    GatewayOrder createOrder(PaymentId paymentId, Money amount);

    /**
     * The order opened earlier for the payment, found by its receipt. A call to createOrder that timed out may still
     * have opened one, so a retry looks for it first instead of opening a second order.
     */
    Optional<GatewayOrder> findOrder(PaymentId paymentId);

    /**
     * Stops the gateway order from taking money, once our payment ended without being paid. A gateway order that is
     * already closed, or that the customer paid just now, is left as it is and the call returns normally: money
     * captured that way reaches us as a capture after the end and goes back as a refund. A gateway that cannot close
     * its orders does nothing.
     */
    void closeOrder(String gatewayOrderId);

    /** The captured payment of the gateway order, or empty when the customer has not paid it. */
    Optional<CapturedPayment> findCapturedPayment(String gatewayOrderId);

    /**
     * Asks the gateway to give the whole amount of a captured payment back to the customer. The reference goes with
     * it, and its idempotency key makes a second call for the same round return the refund the first call made, so a
     * call that timed out can be made again. A gateway that answers but will not make the refund, such as for a low
     * balance, gives {@link GatewayRefund#refused}, which trying again does not fix.
     */
    GatewayRefund refund(String gatewayPaymentId, Money amount, RefundReference reference);

    /** The refund as the gateway sees it now; for a refund whose webhook did not come. */
    GatewayRefund findRefund(String gatewayRefundId);
}