package com.binaydungdung.quickcommerce.payment.gateway;

import com.binaydungdung.quickcommerce.payment.api.PaymentId;
import com.binaydungdung.quickcommerce.shareddomain.money.Money;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A gateway that lives in memory, for running the app on a laptop and in tests: no money moves. It forgets everything
 * when the app stops, and each instance has its own, so it is never for a deployment with real customers. A real
 * gateway's client replaces this bean.
 */
public class SimulatedPaymentGateway implements PaymentGateway {

    private static final Logger log = LoggerFactory.getLogger(SimulatedPaymentGateway.class);

    private final Map<String, Money> orders = new ConcurrentHashMap<>();
    private final Map<String, CapturedPayment> captured = new ConcurrentHashMap<>();

    public SimulatedPaymentGateway() {
        log.warn("Payments go to the simulated gateway: no money moves");
    }

    @Override
    public GatewayOrder createOrder(PaymentId paymentId, Money amount) {
        String id = "sim_order_" + UUID.randomUUID();
        orders.put(id, amount);
        return new GatewayOrder(id);
    }

    @Override
    public Optional<CapturedPayment> findCapturedPayment(String gatewayOrderId) {
        return Optional.ofNullable(captured.get(gatewayOrderId));
    }

    /** Pays the gateway order in full, as a customer would on the checkout screen. */
    public CapturedPayment pay(String gatewayOrderId) {
        Money amount = orders.get(gatewayOrderId);
        if (amount == null) {
            throw new IllegalArgumentException("There is no gateway order " + gatewayOrderId);
        }
        return captured.computeIfAbsent(gatewayOrderId,
                id -> new CapturedPayment("sim_pay_" + UUID.randomUUID(), amount));
    }
}