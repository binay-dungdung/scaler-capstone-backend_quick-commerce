package com.binaydungdung.quickcommerce.payment.gateway;

import com.binaydungdung.quickcommerce.payment.api.PaymentId;
import com.binaydungdung.quickcommerce.shareddomain.money.Money;

import java.util.Optional;

/**
 * The calls we make to the payment gateway. Each one goes over the network, so none is made inside a database
 * transaction. Every method throws {@link GatewayUnavailableException} when the gateway does not answer in time or
 * answers with an error.
 */
public interface PaymentGateway {

    /**
     * Opens an order at the gateway for the amount, which the customer then pays on the gateway's checkout screen.
     * Our payment id goes with it as the receipt, so the gateway's dashboard shows which payment an order is for.
     */
    GatewayOrder createOrder(PaymentId paymentId, Money amount);

    /** The captured payment of the gateway order, or empty when the customer has not paid it. */
    Optional<CapturedPayment> findCapturedPayment(String gatewayOrderId);
}