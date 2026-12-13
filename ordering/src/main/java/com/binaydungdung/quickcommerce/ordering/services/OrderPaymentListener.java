package com.binaydungdung.quickcommerce.ordering.services;

import com.binaydungdung.quickcommerce.payment.api.PaymentDetails;
import com.binaydungdung.quickcommerce.payment.api.PaymentListener;
import org.springframework.stereotype.Component;

/**
 * Confirms an online order when its payment is paid, and cancels it when nobody paid in time. Both run inside the
 * payment module's transaction, so the payment and its order change together or not at all.
 */
@Component
public class OrderPaymentListener implements PaymentListener {

    private final DefaultOrderService orders;

    public OrderPaymentListener(DefaultOrderService orders) {
        this.orders = orders;
    }

    @Override
    public void paymentPaid(PaymentDetails payment) {
        orders.confirmPaid(payment);
    }

    @Override
    public void paymentExpired(PaymentDetails payment) {
        orders.cancelUnpaid(payment);
    }
}
