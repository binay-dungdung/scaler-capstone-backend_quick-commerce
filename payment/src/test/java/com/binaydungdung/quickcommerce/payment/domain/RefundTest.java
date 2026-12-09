package com.binaydungdung.quickcommerce.payment.domain;

import com.binaydungdung.quickcommerce.payment.api.GatewayName;
import com.binaydungdung.quickcommerce.payment.api.RefundReason;
import com.binaydungdung.quickcommerce.payment.api.RefundStatus;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static com.binaydungdung.quickcommerce.payment.TestPayments.NOW;
import static com.binaydungdung.quickcommerce.payment.TestPayments.rupees;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RefundTest {

    private static final Instant LATER = NOW.plus(Duration.ofMinutes(5));
    private static final Instant LEASE_ENDS = LATER.plus(Duration.ofMinutes(2));

    @Test
    void aRefundIsForTheWholePaymentAtItsGatewayAndIsDueAtOnce() {
        Payment payment = paid();

        Refund refund = Refund.request(payment, RefundReason.ORDER_CANCELLED, LATER);

        assertThat(refund.getStatus()).isEqualTo(RefundStatus.PENDING);
        assertThat(refund.getPaymentId()).isEqualTo(payment.getId());
        assertThat(refund.getOrderId()).isEqualTo(payment.getOrderId());
        assertThat(refund.getAmount()).isEqualTo(rupees("149.50"));
        assertThat(refund.getGateway()).isEqualTo(GatewayName.RAZORPAY);
        assertThat(refund.getGatewayPaymentId()).isEqualTo("pay_29QQoUBi66xm2f");
        assertThat(refund.getRound()).isEqualTo(1);
        assertThat(refund.getAttempts()).isZero();
        assertThat(refund.getNextAttemptAt()).isEqualTo(LATER);
        assertThat(refund.isWithTheJob()).isTrue();
    }

    @Test
    void onlyMoneyTheGatewayCapturedIsRefundedAndForTheRightReason() {
        Payment pending = withGatewayOrder();
        Payment paid = paid();
        Payment paidAfterEnd = withGatewayOrder();
        paidAfterEnd.markExpired(NOW.plusSeconds(600));
        paidAfterEnd.recordPaidAfterEnd("pay_late", NOW.plusSeconds(700));

        assertThatThrownBy(() -> Refund.request(pending, RefundReason.ORDER_CANCELLED, LATER))
                .hasMessageContaining("never paid");
        assertThatThrownBy(() -> Refund.request(paid, RefundReason.PAID_AFTER_END, LATER))
                .hasMessageContaining("not paid after it ended");
        assertThatThrownBy(() -> Refund.request(paidAfterEnd, RefundReason.ORDER_CANCELLED, LATER))
                .hasMessageContaining("only a PAID payment");
        assertThat(Refund.request(paidAfterEnd, RefundReason.PAID_AFTER_END, LATER).getGatewayPaymentId())
                .isEqualTo("pay_late");
    }

    @Test
    void aClaimCountsAnAttemptAndHoldsTheRefundUntilTheLeaseEnds() {
        Refund refund = Refund.request(paid(), RefundReason.ORDER_CANCELLED, NOW);

        refund.claim(LATER, LEASE_ENDS);

        assertThat(refund.getAttempts()).isEqualTo(1);
        assertThat(refund.getNextAttemptAt()).isEqualTo(LEASE_ENDS);
        assertThat(refund.stillClaimedBy(1, RefundStatus.PENDING)).isTrue();
        assertThat(refund.stillClaimedBy(0, RefundStatus.PENDING)).isFalse();
        assertThat(refund.stillClaimedBy(1, RefundStatus.PROCESSING)).isFalse();
    }

    @Test
    void theGatewayTakesTheRefundThenTheMoneyArrives() {
        Refund refund = Refund.request(paid(), RefundReason.ORDER_CANCELLED, NOW);
        refund.claim(NOW, LEASE_ENDS);
        refund.retryLater("timed out", LATER, NOW);

        refund.markProcessing("rfnd_1", LATER.plus(Duration.ofHours(6)), LATER);
        assertThat(refund.getStatus()).isEqualTo(RefundStatus.PROCESSING);
        assertThat(refund.getGatewayRefundId()).isEqualTo("rfnd_1");
        assertThat(refund.getNextAttemptAt()).isEqualTo(LATER.plus(Duration.ofHours(6)));
        assertThat(refund.getLastError()).isNull();

        refund.markRefunded("rfnd_1", LATER.plusSeconds(60));
        assertThat(refund.getStatus()).isEqualTo(RefundStatus.REFUNDED);
        assertThat(refund.getRefundedAt()).isEqualTo(LATER.plusSeconds(60));
        assertThat(refund.getNextAttemptAt()).isNull();
        assertThat(refund.isWithTheJob()).isFalse();
        assertThatThrownBy(() -> refund.markProcessing("rfnd_1", LATER, LATER))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void aRefundKeepsTheGatewayRefundItWasGivenInARound() {
        Refund refund = Refund.request(paid(), RefundReason.ORDER_CANCELLED, NOW);
        refund.markProcessing("rfnd_1", LATER, NOW);

        assertThatThrownBy(() -> refund.markRefunded("rfnd_2", LATER))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("rfnd_1");
    }

    @Test
    void aRefusedRefundFailsWithoutAGatewayRefundAndItsReasonIsKept() {
        Refund refund = Refund.request(paid(), RefundReason.ORDER_CANCELLED, NOW);

        refund.markFailed(null, " Your account does not have enough balance ", LATER);

        assertThat(refund.getStatus()).isEqualTo(RefundStatus.FAILED);
        assertThat(refund.getGatewayRefundId()).isNull();
        assertThat(refund.getFailureReason()).isEqualTo("Your account does not have enough balance");
        assertThat(refund.getFailedAt()).isEqualTo(LATER);
        assertThat(refund.getNextAttemptAt()).isNull();
        assertThatThrownBy(() -> refund.markFailed(null, "again", LATER)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> refund.retryLater("timed out", LATER, LATER))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void aRefundedRefundCanStillFailWhenTheBankSendsTheMoneyBack() {
        Refund refund = Refund.request(paid(), RefundReason.ORDER_CANCELLED, NOW);
        refund.markRefunded("re_1", NOW);

        refund.markFailed("re_1", "expired_or_canceled_card", LATER);

        assertThat(refund.getStatus()).isEqualTo(RefundStatus.FAILED);
        assertThat(refund.getRefundedAt()).isEqualTo(NOW);
        assertThat(refund.getFailedAt()).isEqualTo(LATER);
    }

    @Test
    void aFailedRefundIsSentAgainAsTheNextRoundWithTheFailureKept() {
        Refund refund = Refund.request(paid(), RefundReason.ORDER_CANCELLED, NOW);
        refund.claim(NOW, LEASE_ENDS);
        refund.markProcessing("rfnd_1", LATER, NOW);
        refund.markFailed("rfnd_1", "Razorpay could not pay the refund out", NOW.plusSeconds(60));

        refund.sendAgain(LATER);

        assertThat(refund.getStatus()).isEqualTo(RefundStatus.PENDING);
        assertThat(refund.getRound()).isEqualTo(2);
        assertThat(refund.getAttempts()).isEqualTo(1);
        assertThat(refund.getGatewayRefundId()).isNull();
        assertThat(refund.getFailureReason()).isNull();
        assertThat(refund.getFailedAt()).isNull();
        assertThat(refund.getNextAttemptAt()).isEqualTo(LATER);
        assertThat(refund.getLastError()).isEqualTo("Round 1 (rfnd_1) failed: Razorpay could not pay the refund out");
        assertThatThrownBy(() -> refund.sendAgain(LATER)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void longErrorsAndReasonsAreCutToFitTheirColumns() {
        Refund refund = Refund.request(paid(), RefundReason.ORDER_CANCELLED, NOW);

        refund.retryLater("e".repeat(600), LATER, NOW);
        refund.markFailed(null, "r".repeat(300), LATER);

        assertThat(refund.getLastError()).hasSize(Refund.MAX_ERROR_LENGTH);
        assertThat(refund.getFailureReason()).hasSize(Refund.MAX_REASON_LENGTH);
    }

    private static Payment withGatewayOrder() {
        Payment payment = Payment.start(UUID.randomUUID(), UUID.randomUUID(), rupees("149.50"), NOW,
                NOW.plusSeconds(600));
        payment.attachGatewayOrder(GatewayName.RAZORPAY, "order_IluGWxBm9U8zJ8", null, NOW);
        return payment;
    }

    private static Payment paid() {
        Payment payment = withGatewayOrder();
        payment.markPaid("pay_29QQoUBi66xm2f", NOW.plusSeconds(60));
        return payment;
    }
}
