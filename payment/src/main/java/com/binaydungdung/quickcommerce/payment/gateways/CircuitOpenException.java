package com.binaydungdung.quickcommerce.payment.gateways;

/**
 * The gateway was not called because its circuit is open: it failed too many times in a row a moment ago. Callers
 * treat it like any other unavailable gateway.
 */
public class CircuitOpenException extends GatewayUnavailableException {

    public CircuitOpenException(String message) {
        super(message);
    }
}
