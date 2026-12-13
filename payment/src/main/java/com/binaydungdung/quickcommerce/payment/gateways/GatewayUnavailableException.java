package com.binaydungdung.quickcommerce.payment.gateways;

/** The gateway did not answer in time or answered with an error. Trying again later may work. */
public class GatewayUnavailableException extends RuntimeException {

    public GatewayUnavailableException(String message) {
        super(message);
    }

    public GatewayUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}