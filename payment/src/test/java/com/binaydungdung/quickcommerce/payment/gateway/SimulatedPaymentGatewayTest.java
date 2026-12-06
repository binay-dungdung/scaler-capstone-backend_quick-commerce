package com.binaydungdung.quickcommerce.payment.gateway;

import com.binaydungdung.quickcommerce.payment.api.GatewayName;
import com.binaydungdung.quickcommerce.payment.api.PaymentId;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static com.binaydungdung.quickcommerce.payment.TestPayments.rupees;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SimulatedPaymentGatewayTest {

    private final SimulatedPaymentGateway gateway = new SimulatedPaymentGateway();

    @Test
    void anOrderIsCapturedOnlyOnceItIsPaidAndPayingAgainChangesNothing() {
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
    void thePaymentsFirstOrderIsFoundByItsPaymentId() {
        PaymentId paymentId = new PaymentId(UUID.randomUUID());
        assertThat(gateway.findOrder(paymentId)).isEmpty();

        GatewayOrder first = gateway.createOrder(paymentId, rupees("99"));
        gateway.createOrder(paymentId, rupees("99"));

        assertThat(gateway.findOrder(paymentId)).contains(first);
    }

    @Test
    void anUnknownOrderCannotBePaid() {
        assertThatThrownBy(() -> gateway.pay("sim_order_unknown")).isInstanceOf(IllegalArgumentException.class);
    }
}