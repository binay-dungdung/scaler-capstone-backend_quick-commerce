package com.binaydungdung.quickcommerce.payment.gateway;

import com.binaydungdung.quickcommerce.payment.api.GatewayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PaymentGatewaysTest {

    private final SimulatedPaymentGateway simulated = new SimulatedPaymentGateway();

    @Test
    void newPaymentsGoToTheNamedGatewayAndAnyGatewayThatIsOnCanBeFound() {
        PaymentGateways gateways = new PaymentGateways(List.of(simulated), GatewayName.SIMULATED);

        assertThat(gateways.forNewPayments()).isSameAs(simulated);
        assertThat(gateways.find(GatewayName.SIMULATED)).containsSame(simulated);
        assertThat(gateways.find(GatewayName.RAZORPAY)).isEmpty();
    }

    @Test
    void aGatewayForNewPaymentsThatIsNotOnIsABug() {
        PaymentGateways gateways = new PaymentGateways(List.of(simulated), GatewayName.RAZORPAY);

        assertThatThrownBy(gateways::forNewPayments).hasMessageContaining("RAZORPAY");
    }
}