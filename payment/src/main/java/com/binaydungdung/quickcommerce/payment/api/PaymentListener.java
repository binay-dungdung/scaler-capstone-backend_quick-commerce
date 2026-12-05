package com.binaydungdung.quickcommerce.payment.api;

/**
 * Told when the gateway, not the caller, decides how a payment ends: the customer paid, or nobody paid in time. It is
 * called inside the transaction that changes the payment, so a listener's own changes are saved with it or not at all,
 * and an exception from a listener rolls the payment change back. Ordering will confirm or cancel the order here.
 */
public interface PaymentListener {

    void paymentPaid(PaymentDetails payment);

    void paymentExpired(PaymentDetails payment);
}