package com.binaydungdung.quickcommerce.payment.gateways;

import com.binaydungdung.quickcommerce.payment.api.GatewayName;
import com.binaydungdung.quickcommerce.payment.api.PaymentId;
import com.binaydungdung.quickcommerce.shared.testing.MovableClock;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.binaydungdung.quickcommerce.payment.TestPayments.NOW;
import static com.binaydungdung.quickcommerce.payment.TestPayments.rupees;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PaymentGatewaysTest {

    private final MovableClock clock = new MovableClock(NOW);
    private final SimulatedPaymentGateway simulated = new SimulatedPaymentGateway();
    private final PaymentGateway razorpay = mock(PaymentGateway.class);
    private final GatewayCircuitBreaker simulatedBreaker = breaker(GatewayName.SIMULATED);
    private final GatewayCircuitBreaker razorpayBreaker = breaker(GatewayName.RAZORPAY);

    PaymentGatewaysTest() {
        when(razorpay.name()).thenReturn(GatewayName.RAZORPAY);
    }

    @Test
    void forNewPaymentsShouldReturnMainThenFallbacksInOrder() {
        PaymentGateways gateways = new PaymentGateways(List.of(simulated, razorpay),
                List.of(GatewayName.RAZORPAY, GatewayName.SIMULATED), bothBreakers());

        assertThat(gateways.forNewPayments()).extracting(PaymentGateway::name)
                .containsExactly(GatewayName.RAZORPAY, GatewayName.SIMULATED);
    }

    @Test
    void findShouldReturnOnlyGatewaysThatAreOn() {
        PaymentGateways gateways = new PaymentGateways(List.of(simulated), List.of(GatewayName.SIMULATED),
                Map.of(GatewayName.SIMULATED, simulatedBreaker));

        assertThat(gateways.find(GatewayName.SIMULATED)).get().extracting(PaymentGateway::name)
                .isEqualTo(GatewayName.SIMULATED);
        assertThat(gateways.find(GatewayName.RAZORPAY)).isEmpty();
    }

    @Test
    void findShouldGuardEveryCallWithGatewaysCircuitBreaker() {
        when(razorpay.createOrder(any(), any())).thenThrow(new GatewayUnavailableException("timed out"));
        PaymentGateways gateways = new PaymentGateways(List.of(simulated, razorpay),
                List.of(GatewayName.RAZORPAY, GatewayName.SIMULATED), bothBreakers());
        PaymentGateway guarded = gateways.find(GatewayName.RAZORPAY).orElseThrow();
        PaymentId paymentId = new PaymentId(UUID.randomUUID());

        for (int i = 0; i < 3; i++) {
            assertThatThrownBy(() -> guarded.createOrder(paymentId, rupees("99")))
                    .isNotInstanceOf(CircuitOpenException.class);
        }

        assertThatThrownBy(() -> guarded.findOrder(paymentId)).isInstanceOf(CircuitOpenException.class);
        assertThatThrownBy(() -> gateways.find(GatewayName.RAZORPAY).orElseThrow().findCapturedPayment("order_1"))
                .isInstanceOf(CircuitOpenException.class);
        verify(razorpay, times(3)).createOrder(any(), any());
        assertThat(razorpayBreaker.refusesCalls()).isTrue();
        assertThat(simulatedBreaker.refusesCalls()).isFalse();
        assertThat(gateways.find(GatewayName.SIMULATED).orElseThrow().createOrder(paymentId, rupees("99")).id())
                .startsWith("sim_order_");
    }

    @Test
    void createWhenNewPaymentsGatewayIsOffShouldThrowException() {
        PaymentGateways gateways = new PaymentGateways(List.of(simulated),
                List.of(GatewayName.SIMULATED, GatewayName.RAZORPAY), bothBreakers());

        assertThatThrownBy(gateways::forNewPayments).hasMessageContaining("RAZORPAY");
        assertThatThrownBy(() -> new PaymentGateways(List.of(simulated), List.of(), bothBreakers()))
                .hasMessageContaining("At least one gateway");
    }

    @Test
    void findWhenGatewayHasNoCircuitBreakerShouldThrowException() {
        PaymentGateways gateways = new PaymentGateways(List.of(simulated, razorpay), List.of(GatewayName.SIMULATED),
                Map.of(GatewayName.SIMULATED, simulatedBreaker));

        assertThatThrownBy(() -> gateways.find(GatewayName.RAZORPAY)).hasMessageContaining("RAZORPAY");
    }

    private Map<GatewayName, GatewayCircuitBreaker> bothBreakers() {
        return Map.of(GatewayName.SIMULATED, simulatedBreaker, GatewayName.RAZORPAY, razorpayBreaker);
    }

    private GatewayCircuitBreaker breaker(GatewayName name) {
        return new GatewayCircuitBreaker(name, 3, Duration.ofSeconds(30), clock);
    }
}
