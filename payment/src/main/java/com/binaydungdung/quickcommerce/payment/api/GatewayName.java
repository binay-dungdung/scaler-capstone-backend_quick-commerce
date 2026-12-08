package com.binaydungdung.quickcommerce.payment.api;

/**
 * The payment gateways the app can use. A payment records the gateway that holds its gateway order, so its webhook
 * events, the expiry check and refunds go to that gateway even after new payments move to another one.
 */
public enum GatewayName {
    /** In memory, for laptops and tests: no money moves. */
    SIMULATED,
    RAZORPAY,
    STRIPE
}
