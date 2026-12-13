package com.binaydungdung.quickcommerce.payment.gateways;

import com.binaydungdung.quickcommerce.payment.api.GatewayName;
import com.binaydungdung.quickcommerce.payment.api.PaymentId;
import com.binaydungdung.quickcommerce.payment.api.RefundId;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static com.binaydungdung.quickcommerce.payment.TestPayments.rupees;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SimulatedPaymentGatewayTest {

    private final SimulatedPaymentGateway gateway = new SimulatedPaymentGateway();

    @Test
    void findCapturedPaymentShouldReturnPaymentOnlyAfterPayAndOnce() {
        GatewayOrder order = gateway.createOrder(new PaymentId(UUID.randomUUID()), rupees("99"));
        GatewayOrder other = gateway.createOrder(new PaymentId(UUID.randomUUID()), rupees("45"));
        assertThat(gateway.name()).isEqualTo(GatewayName.SIMULATED);
        assertThat(order.id()).startsWith("sim_order_").isNotEqualTo(other.id());
        assertThat(gateway.findCapturedPayment(order.id())).isEmpty();

        CapturedPayment paid = gateway.pay(order.id());

        assertThat(paid.amount()).isEqualTo(rupees("99"));
        assertThat(gateway.findCapturedPayment(order.id())).contains(paid);
        assertThat(gateway.pay(order.id())).isEqualTo(paid);
        assertThat(gateway.findCapturedPayment(other.id())).isEmpty();
    }

    @Test
    void findOrderShouldReturnFirstOrderOfPayment() {
        PaymentId paymentId = new PaymentId(UUID.randomUUID());
        assertThat(gateway.findOrder(paymentId)).isEmpty();

        GatewayOrder first = gateway.createOrder(paymentId, rupees("99"));
        gateway.createOrder(paymentId, rupees("99"));

        assertThat(gateway.findOrder(paymentId)).contains(first);
    }

    @Test
    void closeOrderShouldStopPayingButKeepPaidOrderPaid() {
        GatewayOrder closed = gateway.createOrder(new PaymentId(UUID.randomUUID()), rupees("99"));
        GatewayOrder paid = gateway.createOrder(new PaymentId(UUID.randomUUID()), rupees("45"));
        CapturedPayment captured = gateway.pay(paid.id());

        gateway.closeOrder(closed.id());
        gateway.closeOrder(closed.id());
        gateway.closeOrder(paid.id());

        assertThat(closed.clientSecret()).isNull();
        assertThat(gateway.isClosed(closed.id())).isTrue();
        assertThatThrownBy(() -> gateway.pay(closed.id())).isInstanceOf(IllegalStateException.class);
        assertThat(gateway.isClosed(paid.id())).isFalse();
        assertThat(gateway.findCapturedPayment(paid.id())).contains(captured);
    }

    @Test
    void payWhenOrderIsUnknownShouldThrowException() {
        assertThatThrownBy(() -> gateway.pay("sim_order_unknown")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void refundShouldTakeOncePerRoundAndEndOnFinish() {
        RefundReference first = new RefundReference(new RefundId(UUID.randomUUID()), 1);

        GatewayRefund taken = gateway.refund("sim_pay_1", rupees("99"), first);

        assertThat(taken.id()).startsWith("sim_refund_");
        assertThat(taken.status()).isEqualTo(GatewayRefund.Status.PROCESSING);
        assertThat(gateway.refund("sim_pay_1", rupees("99"), first)).isEqualTo(taken);
        assertThat(gateway.refund("sim_pay_1", rupees("99"), new RefundReference(first.refundId(), 2)).id())
                .isNotEqualTo(taken.id());
        assertThat(gateway.findRefund(taken.id())).isEqualTo(taken);

        gateway.finishRefund(taken.id(), null);
        assertThat(gateway.findRefund(taken.id()).status()).isEqualTo(GatewayRefund.Status.REFUNDED);
        gateway.finishRefund(taken.id(), "expired_or_canceled_card");
        assertThat(gateway.findRefund(taken.id()))
                .isEqualTo(new GatewayRefund(taken.id(), GatewayRefund.Status.FAILED, "expired_or_canceled_card"));
    }

    @Test
    void findRefundAndFinishRefundWhenUnknownShouldFail() {
        assertThatThrownBy(() -> gateway.findRefund("sim_refund_unknown"))
                .isInstanceOf(GatewayUnavailableException.class);
        assertThatThrownBy(() -> gateway.finishRefund("sim_refund_unknown", null))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
