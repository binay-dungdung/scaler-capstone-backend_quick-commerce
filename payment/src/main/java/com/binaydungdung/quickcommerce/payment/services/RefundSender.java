package com.binaydungdung.quickcommerce.payment.services;

import com.binaydungdung.quickcommerce.payment.api.RefundStatus;
import com.binaydungdung.quickcommerce.payment.gateways.CircuitOpenException;
import com.binaydungdung.quickcommerce.payment.gateways.GatewayRefund;
import com.binaydungdung.quickcommerce.payment.gateways.GatewayUnavailableException;
import com.binaydungdung.quickcommerce.payment.gateways.PaymentGateway;
import com.binaydungdung.quickcommerce.payment.gateways.PaymentGateways;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

import java.util.List;
import java.util.Optional;

/**
 * Sends PENDING refunds to their payment's gateway, and asks the gateway about PROCESSING refunds whose webhook has not
 * come for a while. Every instance runs it. A refund is claimed in a short transaction, the gateway is called with no
 * transaction open, and the answer is written in another short one, so no row lock is held while a gateway answers.
 *
 * <p>A refund goes to the gateway that captured its payment and to no other: the money can only go back the way it
 * came. A gateway that gives no answer, has its circuit open or is turned off gets the refund again later, waiting
 * longer each time; the run goes on with the other refunds. Delivery to the gateway is at least once: an instance
 * that stops after the gateway took a refund but before writing it down leaves the refund PENDING, and the next claim
 * sends it again with the same idempotency key, which gets the same refund back.
 */
public class RefundSender {

    private static final Logger log = LoggerFactory.getLogger(RefundSender.class);

    private final DefaultRefundService refunds;
    private final PaymentGateways gateways;
    private final int batchSize;

    public RefundSender(DefaultRefundService refunds, PaymentGateways gateways, int batchSize) {
        this.refunds = refunds;
        this.gateways = gateways;
        this.batchSize = batchSize;
    }

    @Scheduled(fixedDelayString = "${payment.refunds.interval:PT30S}",
            initialDelayString = "${payment.refunds.interval:PT30S}")
    public void runOnSchedule() {
        Run run = sendDue();
        if (run.changed() > 0 || run.leftForLater() > 0) {
            log.info("refund job changed={} leftForLater={}", run.changed(), run.leftForLater());
        }
    }

    /** Sends or checks every refund that is due, batch after batch, until none is left. */
    public Run sendDue() {
        int changed = 0;
        int leftForLater = 0;
        List<DefaultRefundService.Claim> claimed;
        do {
            claimed = refunds.claimDue(batchSize);
            for (DefaultRefundService.Claim claim : claimed) {
                try {
                    if (handle(claim)) {
                        changed++;
                    } else {
                        leftForLater++;
                    }
                } catch (RuntimeException e) {
                    leftForLater++;
                    log.error("Refund {} could not be handled; it is tried again when its claim runs out",
                            claim.refundId().value(), e);
                }
            }
        } while (claimed.size() == batchSize);
        return new Run(changed, leftForLater);
    }

    /** True when the gateway's answer changed the refund. */
    private boolean handle(DefaultRefundService.Claim claim) {
        Optional<PaymentGateway> gateway = gateways.find(claim.gateway());
        if (gateway.isEmpty()) {
            log.error("Refund {} is for {}, which is not turned on, so it cannot be sent", claim.refundId().value(),
                    claim.gateway());
            refunds.retryLater(claim, claim.gateway() + " is not turned on");
            return false;
        }
        GatewayRefund answer;
        try {
            answer = claim.status() == RefundStatus.PENDING
                    ? gateway.get().refund(claim.gatewayPaymentId(), claim.amount(), claim.reference())
                    : gateway.get().findRefund(claim.gatewayRefundId());
        } catch (CircuitOpenException e) {
            refunds.retryLater(claim, e.getMessage());
            return false;
        } catch (GatewayUnavailableException e) {
            log.warn("{} could not be asked about refund {}: {}", claim.gateway(), claim.refundId().value(),
                    e.getMessage());
            refunds.retryLater(claim, e.getMessage());
            return false;
        }
        return refunds.applyAnswer(claim, answer) && answerChangedStatus(claim, answer);
    }

    /** A PROCESSING refund that is still processing was only checked; that is not a change worth counting. */
    private static boolean answerChangedStatus(DefaultRefundService.Claim claim, GatewayRefund answer) {
        return !(claim.status() == RefundStatus.PROCESSING && answer.status() == GatewayRefund.Status.PROCESSING);
    }

    /** What one run did. leftForLater counts refunds whose gateway gave no answer or that are still processing. */
    public record Run(int changed, int leftForLater) {
    }
}
