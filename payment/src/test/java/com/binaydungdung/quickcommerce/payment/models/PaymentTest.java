package com.binaydungdung.quickcommerce.payment.models;

import com.binaydungdung.quickcommerce.payment.api.GatewayName;
import com.binaydungdung.quickcommerce.payment.api.PaymentStatus;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static com.binaydungdung.quickcommerce.payment.TestPayments.NOW;
import static com.binaydungdung.quickcommerce.payment.TestPayments.rupees;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PaymentTest {

    private static final Instant EXPIRES_AT = NOW.plus(Duration.ofMinutes(10));

    @Test
    void aNewPaymentIsPendingWithoutAGatewayOrGatewayOrder() {
        Payment payment = newPayment();

        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.PENDING);
        assertThat(payment.getAmount()).isEqualTo(rupees("149.50"));
        assertThat(payment.getGateway()).isNull();
        assertThat(payment.getGatewayOrderId()).isNull();
        assertThat(payment.getFailedAttempts()).isZero();
        assertThat(payment.isNew()).isTrue();
        assertThat(payment.hasRunOut(EXPIRES_AT.minusSeconds(1))).isFalse();
        assertThat(payment.hasRunOut(EXPIRES_AT)).isTrue();
    }

    @Test
    void aPaymentNeedsAnAmountAndTimeToPay() {
        assertThatThrownBy(() -> Payment.start(UUID.randomUUID(), UUID.randomUUID(), rupees("0"), NOW, EXPIRES_AT))
                .hasMessageContaining("amount");
        assertThatThrownBy(() -> Payment.start(UUID.randomUUID(), UUID.randomUUID(), rupees("10"), NOW, NOW))
                .hasMessageContaining("expiresAt");
    }

    @Test
    void aGatewayOrderIsAttachedOnceAndThePaymentStaysWithItsGateway() {
        Payment payment = newPayment();

        payment.attachGatewayOrder(GatewayName.RAZORPAY, "order_1", null, NOW);

        assertThat(payment.getGateway()).isEqualTo(GatewayName.RAZORPAY);
        assertThat(payment.getGatewayOrderId()).isEqualTo("order_1");
        assertThat(payment.getClientSecret()).isNull();
        assertThatThrownBy(() -> payment.attachGatewayOrder(GatewayName.SIMULATED, "order_2", null, NOW))
                .isInstanceOf(IllegalStateException.class);
        assertThat(payment.getGateway()).isEqualTo(GatewayName.RAZORPAY);
    }

    @Test
    void aStripePaymentKeepsItsClientSecretForTheCheckoutScreen() {
        Payment payment = newPayment();

        payment.attachGatewayOrder(GatewayName.STRIPE, "pi_1", "pi_1_secret_2", NOW);

        assertThat(payment.getGatewayOrderId()).isEqualTo("pi_1");
        assertThat(payment.getClientSecret()).isEqualTo("pi_1_secret_2");
    }

    @Test
    void aPaymentCanBePaidOnlyWhilePendingWithAGatewayOrderAndBeforeItsTimeRunsOut() {
        Payment withoutOrder = newPayment();
        Payment opened = newPayment();
        opened.attachGatewayOrder(GatewayName.RAZORPAY, "order_1", null, NOW);
        Payment paid = newPayment();
        paid.attachGatewayOrder(GatewayName.RAZORPAY, "order_2", null, NOW);
        paid.markPaid("pay_2", NOW.plusSeconds(30));
        Payment cancelled = newPayment();
        cancelled.attachGatewayOrder(GatewayName.RAZORPAY, "order_3", null, NOW);
        cancelled.markCancelled(NOW.plusSeconds(30));

        assertThat(withoutOrder.canBePaid(NOW)).isFalse();
        assertThat(opened.canBePaid(NOW)).isTrue();
        assertThat(opened.canBePaid(EXPIRES_AT.minusSeconds(1))).isTrue();
        assertThat(opened.canBePaid(EXPIRES_AT)).isFalse();
        assertThat(paid.canBePaid(NOW.plusSeconds(60))).isFalse();
        assertThat(cancelled.canBePaid(NOW.plusSeconds(60))).isFalse();
    }

    @Test
    void failedAttemptsAreCountedAndTheLatestReasonIsKeptShort() {
        Payment payment = newPayment();

        payment.recordFailedAttempt("Card declined by the bank", NOW);
        payment.recordFailedAttempt("x".repeat(300), NOW.plusSeconds(5));

        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.PENDING);
        assertThat(payment.getFailedAttempts()).isEqualTo(2);
        assertThat(payment.getLastFailureReason()).hasSize(Payment.MAX_REASON_LENGTH);
        assertThat(payment.getUpdatedAt()).isEqualTo(NOW.plusSeconds(5));
    }

    @Test
    void aPaidPaymentCannotExpireOrBeCancelled() {
        Payment payment = newPayment();

        payment.markPaid("pay_1", NOW);

        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.PAID);
        assertThat(payment.getGatewayPaymentId()).isEqualTo("pay_1");
        assertThat(payment.getPaidAt()).isEqualTo(NOW);
        assertThat(payment.getEndedAt()).isNull();
        assertThatThrownBy(() -> payment.markExpired(NOW)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> payment.markCancelled(NOW)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> payment.recordFailedAttempt("late", NOW)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void aCaptureAfterThePaymentEndedIsKeptButTheStatusStays() {
        Payment payment = newPayment();
        payment.markExpired(EXPIRES_AT);

        payment.recordPaidAfterEnd("pay_late", EXPIRES_AT.plusSeconds(30));

        assertThat(payment.getStatus()).isEqualTo(PaymentStatus.EXPIRED);
        assertThat(payment.getEndedAt()).isEqualTo(EXPIRES_AT);
        assertThat(payment.getPaidAt()).isEqualTo(EXPIRES_AT.plusSeconds(30));
        assertThatThrownBy(() -> payment.recordPaidAfterEnd("pay_again", NOW))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> payment.markPaid("pay_again", NOW)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void aPendingPaymentCannotBeTakenAsPaidAfterEnd() {
        assertThatThrownBy(() -> newPayment().recordPaidAfterEnd("pay_1", NOW))
                .isInstanceOf(IllegalStateException.class);
    }

    private static Payment newPayment() {
        return Payment.start(UUID.randomUUID(), UUID.randomUUID(), rupees("149.50"), NOW, EXPIRES_AT);
    }
}