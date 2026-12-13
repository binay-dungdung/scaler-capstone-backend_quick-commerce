package com.binaydungdung.quickcommerce.payment.services;

import com.binaydungdung.quickcommerce.payment.api.PaymentDetails;
import com.binaydungdung.quickcommerce.payment.api.PaymentListener;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/** Keeps what it was told, as "PAID orderId" or "EXPIRED orderId". It can be told to fail, as a broken one would. */
class RecordingPaymentListener implements PaymentListener {

    private final List<String> heard = new CopyOnWriteArrayList<>();
    private volatile boolean failing;

    @Override
    public void paymentPaid(PaymentDetails payment) {
        hear("PAID", payment);
    }

    @Override
    public void paymentExpired(PaymentDetails payment) {
        hear("EXPIRED", payment);
    }

    List<String> heardAbout(UUID orderId) {
        return heard.stream().filter(entry -> entry.endsWith(orderId.toString())).toList();
    }

    void failFromNowOn(boolean failing) {
        this.failing = failing;
    }

    private void hear(String what, PaymentDetails payment) {
        if (failing) {
            throw new IllegalStateException("listener failed");
        }
        heard.add(what + " " + payment.orderId());
    }
}