package com.binaydungdung.quickcommerce.payment.gateways;

import com.binaydungdung.quickcommerce.payment.api.GatewayName;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The gateways that are turned on, each behind its own circuit breaker, and the order in which they are tried for new
 * payments: the main gateway first, then the fallbacks. A payment that already has a gateway order stays with the
 * gateway that holds it, so turning a gateway off while it still holds pending payments leaves those payments for the
 * expiry job to report.
 */
public class PaymentGateways {

    private final List<PaymentGateway> gateways;
    private final List<GatewayName> forNewPayments;
    private final Map<GatewayName, GatewayCircuitBreaker> breakers;

    /**
     * @param forNewPayments the gateways that may open new payments' gateway orders, the main one first
     * @param breakers       a circuit breaker for every gateway that is turned on
     */
    public PaymentGateways(List<PaymentGateway> gateways, List<GatewayName> forNewPayments,
                           Map<GatewayName, GatewayCircuitBreaker> breakers) {
        if (forNewPayments.isEmpty()) {
            throw new IllegalArgumentException("At least one gateway must open new payments");
        }
        this.gateways = List.copyOf(gateways);
        this.forNewPayments = List.copyOf(forNewPayments);
        this.breakers = Map.copyOf(breakers);
    }

    /** The gateways that may open new payments' gateway orders, in the order to try them. */
    public List<PaymentGateway> forNewPayments() {
        return forNewPayments.stream()
                .map(name -> find(name).orElseThrow(() -> new IllegalStateException(
                        "The gateway for new payments " + name + " is not turned on")))
                .toList();
    }

    /** The gateway behind its circuit breaker, or empty when it is not turned on. */
    public Optional<PaymentGateway> find(GatewayName name) {
        return gateways.stream()
                .filter(gateway -> gateway.name() == name)
                .findFirst()
                .map(gateway -> new GuardedPaymentGateway(gateway, breaker(name)));
    }

    private GatewayCircuitBreaker breaker(GatewayName name) {
        GatewayCircuitBreaker breaker = breakers.get(name);
        if (breaker == null) {
            throw new IllegalStateException("The gateway " + name + " has no circuit breaker");
        }
        return breaker;
    }
}
