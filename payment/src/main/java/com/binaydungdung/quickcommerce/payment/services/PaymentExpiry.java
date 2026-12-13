package com.binaydungdung.quickcommerce.payment.services;

import com.binaydungdung.quickcommerce.payment.repositories.RunOutPayment;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

import java.util.List;

/**
 * Ends pending payments whose time to pay ran out. Each one is checked with its own gateway first, since its webhook
 * may have been lost; one the customer did pay becomes PAID. A payment whose gateway cannot be asked is left for the
 * next run, and the run goes on with the others, so payments at a gateway that is up still end while another gateway
 * is down. The down gateway is not asked again and again: after a few failures its circuit opens and the calls fail
 * at once. A run reads each payment once, in (expiresAt, id) order, so the payments it leaves are not read again.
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
                .description("Payments left pending past their time because their gateway could not be asked")
                .register(meters);
    }

    @Scheduled(fixedDelayString = "${payment.expiry.interval:PT30S}",
            initialDelayString = "${payment.expiry.interval:PT30S}")
    public void runOnSchedule() {
        Run run = expireRunOut();
        if (run.expired() > 0 || run.paid() > 0 || run.leftPending() > 0) {
            log.info("payment expiry expired={} paid={} leftPending={}", run.expired(), run.paid(),
                    run.leftPending());
        }
    }

    /** Ends the payments whose time ran out, batch after batch, until every one was looked at once. */
    public Run expireRunOut() {
        int expired = 0;
        int paid = 0;
        int leftPending = 0;
        RunOutPayment after = RunOutPayment.START;
        List<RunOutPayment> batch;
        do {
            batch = payments.findRunOut(after, batchSize);
            for (RunOutPayment payment : batch) {
                switch (payments.expire(payment.id())) {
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
                        leftPending++;
                        unavailableCounter.increment();
                    }
                }
                after = payment;
            }
        } while (batch.size() == batchSize);
        return new Run(expired, paid, leftPending);
    }

    /** What one run did. leftPending counts payments whose gateway could not be asked; the next run tries again. */
    public record Run(int expired, int paid, int leftPending) {
    }
}