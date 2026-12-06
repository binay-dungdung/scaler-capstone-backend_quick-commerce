package com.binaydungdung.quickcommerce.payment.gateway;

import com.binaydungdung.quickcommerce.payment.api.GatewayName;

import java.util.List;
import java.util.Optional;

/**
 * The gateways that are turned on, and the one that opens the gateway orders of new payments. A payment that already
 * has a gateway order stays with the gateway that holds it, so turning a gateway off while it still holds pending
 * payments leaves those payments for the expiry job to report.
 */
public class PaymentGateways {

    private final List<PaymentGateway> gateways;
    private final GatewayName forNewPayments;

    public PaymentGateways(List<PaymentGateway> gateways, GatewayName forNewPayments) {
        this.gateways = List.copyOf(gateways);
        this.forNewPayments = forNewPayments;
    }

    /** The gateway that opens new payments' gateway orders. */
    public PaymentGateway forNewPayments() {
        return find(forNewPayments).orElseThrow(() -> new IllegalStateException(
                "The gateway for new payments, " + forNewPayments + ", is not turned on"));
    }

    /** The gateway, or empty when it is not turned on. */
    public Optional<PaymentGateway> find(GatewayName name) {
        return gateways.stream().filter(gateway -> gateway.name() == name).findFirst();
    }
}