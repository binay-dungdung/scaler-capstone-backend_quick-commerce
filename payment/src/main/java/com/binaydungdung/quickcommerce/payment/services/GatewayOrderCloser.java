package com.binaydungdung.quickcommerce.payment.services;

import com.binaydungdung.quickcommerce.payment.gateways.CircuitOpenException;
import com.binaydungdung.quickcommerce.payment.gateways.GatewayUnavailableException;
import com.binaydungdung.quickcommerce.payment.gateways.PaymentGateway;
import com.binaydungdung.quickcommerce.payment.gateways.PaymentGateways;
import com.binaydungdung.quickcommerce.payment.repositories.EndedPayment;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Closes the gateway orders of payments that expired or were cancelled unpaid, so that a customer who still has the
 * checkout screen open cannot pay for an order that is gone. That saves a refund, and the customer's wait for it.
 *
 * <p>Payments end inside transactions, often the order's, where no gateway may be called; this job calls the gateway
 * afterwards with no transaction open, and remembers each closed order on its payment. A gateway order that cannot be
 * closed now, because its gateway gives no answer, has its circuit open or is turned off, is tried on later runs until
 * stopAfter has passed since its payment ended. A run reads each payment once, in (endedAt, id) order.
 *
 * <p>Every instance runs the job. Two instances can close the same gateway order; closing a closed order changes
 * nothing, so no claim on the payment is needed. A customer who pays in the moment before the order is closed is not
 * lost either: that capture comes in after the payment ended and is refunded.
 */
public class GatewayOrderCloser {

    private static final Logger log = LoggerFactory.getLogger(GatewayOrderCloser.class);

    private final DefaultPaymentService payments;
    private final PaymentGateways gateways;
    private final int batchSize;
    private final Duration stopAfter;
    private final Clock clock;
    private final Counter closedCounter;

    public GatewayOrderCloser(DefaultPaymentService payments, PaymentGateways gateways, int batchSize,
                              Duration stopAfter, Clock clock, MeterRegistry meters) {
        this.payments = payments;
        this.gateways = gateways;
        this.batchSize = batchSize;
        this.stopAfter = stopAfter;
        this.clock = clock;
        this.closedCounter = Counter.builder("payment.gateway_orders.closed")
                .description("Gateway orders closed because their payment ended unpaid").register(meters);
    }

    @Scheduled(fixedDelayString = "${payment.gateway-order-closing.interval:PT30S}",
            initialDelayString = "${payment.gateway-order-closing.interval:PT30S}")
    public void runOnSchedule() {
        Run run = closeEnded();
        if (run.closed() > 0 || run.leftOpen() > 0) {
            log.info("gateway order closing closed={} leftOpen={}", run.closed(), run.leftOpen());
        }
    }

    /** Closes the gateway orders of ended payments, batch after batch, until every one was looked at once. */
    public Run closeEnded() {
        Instant endedAfter = clock.instant().minus(stopAfter);
        int closed = 0;
        int leftOpen = 0;
        EndedPayment after = EndedPayment.START;
        List<EndedPayment> batch;
        do {
            batch = payments.findOrdersToClose(endedAfter, after, batchSize);
            for (EndedPayment payment : batch) {
                if (close(payment)) {
                    closed++;
                    closedCounter.increment();
                } else {
                    leftOpen++;
                }
                after = payment;
            }
        } while (batch.size() == batchSize);
        return new Run(closed, leftOpen);
    }

    private boolean close(EndedPayment payment) {
        Optional<PaymentGateway> gateway = gateways.find(payment.gatewayName());
        if (gateway.isEmpty()) {
            log.error("Payment {} is at {}, which is not turned on, so its gateway order cannot be closed",
                    payment.id(), payment.gateway());
            return false;
        }
        try {
            gateway.get().closeOrder(payment.gatewayOrderId());
        } catch (CircuitOpenException e) {
            return false;
        } catch (GatewayUnavailableException e) {
            log.warn("{} order {} of payment {} could not be closed: {}", payment.gateway(), payment.gatewayOrderId(),
                    payment.id(), e.getMessage());
            return false;
        }
        payments.markGatewayOrderClosed(payment.id());
        return true;
    }

    /** What one run did. leftOpen counts gateway orders that could not be closed now; later runs try again. */
    public record Run(int closed, int leftOpen) {
    }
}
