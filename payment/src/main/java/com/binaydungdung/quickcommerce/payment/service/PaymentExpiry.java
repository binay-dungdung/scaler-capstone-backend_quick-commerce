package com.binaydungdung.quickcommerce.payment.service;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

import java.util.List;
import java.util.UUID;

/**
 * Ends pending payments whose time to pay ran out. Each one is checked with the gateway first, since its webhook may
 * have been lost; one the customer did pay becomes PAID. A payment the gateway cannot be asked about is left for the
 * next run, and the run stops there, so a gateway that is down is not asked again and again in one run.
 *
 * <p>Every instance runs the job. Two instances can pick the same payment, but each change is made with the row
 * locked and only to a payment still pending, so a payment ends once. The counters payment.payments.expired,
 * payment.payments.paid_at_expiry and payment.expiry.gateway_unavailable count what the runs did.
 */
public class PaymentExpiry {

    private static final Logger log = LoggerFactory.getLogger(PaymentExpiry.class);

    private final DefaultPaymentService payments;
    private final int batchSize;
    private final Counter expiredCounter;
    private final Counter paidCounter;
    private final Counter unavailableCounter;

    public PaymentExpiry(DefaultPaymentService payments, int batchSize, MeterRegistry meters) {
        this.payments = payments;
        this.batchSize = batchSize;
        this.expiredCounter = Counter.builder("payment.payments.expired")
                .description("Payments nobody paid in time").register(meters);
        this.paidCounter = Counter.builder("payment.payments.paid_at_expiry")
                .description("Payments found paid at the gateway when their time ran out; the webhook never came")
                .register(meters);
        this.unavailableCounter = Counter.builder("payment.expiry.gateway_unavailable")
                .description("Expiry runs stopped because the gateway could not be asked").register(meters);
    }

    @Scheduled(fixedDelayString = "${payment.expiry.interval:PT30S}",
            initialDelayString = "${payment.expiry.interval:PT30S}")
    public void runOnSchedule() {
        Run run = expireRunOut();
        if (run.expired() > 0 || run.paid() > 0) {
            log.info("payment expiry expired={} paid={}", run.expired(), run.paid());
        }
    }

    /** Ends the payments whose time ran out, batch after batch, until none is left or the gateway is down. */
    public Run expireRunOut() {
        int expired = 0;
        int paid = 0;
        List<UUID> batch;
        do {
            batch = payments.findRunOut(batchSize);
            for (UUID paymentId : batch) {
                switch (payments.expire(paymentId)) {
                    case EXPIRED -> {
                        expired++;
                        expiredCounter.increment();
                    }
                    case PAID -> {
                        paid++;
                        paidCounter.increment();
                    }
                    case ALREADY_ENDED -> {
                    }
                    case GATEWAY_UNAVAILABLE -> {
                        unavailableCounter.increment();
                        return new Run(expired, paid, true);
                    }
                }
            }
        } while (batch.size() == batchSize);
        return new Run(expired, paid, false);
    }

    /** What one run did. stoppedEarly says the gateway could not be asked and some payments were left. */
    public record Run(int expired, int paid, boolean stoppedEarly) {
    }
}