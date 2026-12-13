package com.binaydungdung.quickcommerce.payment.gateways;

import com.binaydungdung.quickcommerce.payment.api.GatewayName;
import com.binaydungdung.quickcommerce.payment.api.PaymentId;
import com.binaydungdung.quickcommerce.shared.domain.money.Money;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A gateway that lives in memory, for running the app on a laptop and in tests: no money moves. It forgets everything
 * when the app stops, and each instance has its own, so it is never for a deployment with real customers.
 */
public class SimulatedPaymentGateway implements PaymentGateway {

    private static final Logger log = LoggerFactory.getLogger(SimulatedPaymentGateway.class);

    private final Map<String, Money> orders = new ConcurrentHashMap<>();
    private final Map<PaymentId, GatewayOrder> ordersByPayment = new ConcurrentHashMap<>();
    private final Map<String, CapturedPayment> captured = new ConcurrentHashMap<>();
    private final Set<String> closed = ConcurrentHashMap.newKeySet();
    private final Map<String, GatewayRefund> refundsByKey = new ConcurrentHashMap<>();
    private final Map<String, GatewayRefund> refunds = new ConcurrentHashMap<>();

    public SimulatedPaymentGateway() {
        log.warn("The simulated gateway is turned on: no money moves through it");
    }

    @Override
    public GatewayName name() {
        return GatewayName.SIMULATED;
    }

    @Override
    public GatewayOrder createOrder(PaymentId paymentId, Money amount) {
        GatewayOrder order = new GatewayOrder("sim_order_" + UUID.randomUUID());
        orders.put(order.id(), amount);
        ordersByPayment.putIfAbsent(paymentId, order);
        return order;
    }

    @Override
    public Optional<GatewayOrder> findOrder(PaymentId paymentId) {
        return Optional.ofNullable(ordersByPayment.get(paymentId));
    }

    /** A closed order can no longer be paid; one that was paid stays paid. */
    @Override
    public void closeOrder(String gatewayOrderId) {
        if (!captured.containsKey(gatewayOrderId)) {
            closed.add(gatewayOrderId);
        }
    }

    public boolean isClosed(String gatewayOrderId) {
        return closed.contains(gatewayOrderId);
    }

    @Override
    public Optional<CapturedPayment> findCapturedPayment(String gatewayOrderId) {
        return Optional.ofNullable(captured.get(gatewayOrderId));
    }

    /** Pays the gateway order in full, as a customer would on the checkout screen. A closed order cannot be paid. */
    public CapturedPayment pay(String gatewayOrderId) {
        Money amount = orders.get(gatewayOrderId);
        if (amount == null) {
            throw new IllegalArgumentException("There is no gateway order " + gatewayOrderId);
        }
        if (closed.contains(gatewayOrderId)) {
            throw new IllegalStateException("Gateway order " + gatewayOrderId + " is closed");
        }
        return captured.computeIfAbsent(gatewayOrderId,
                id -> new CapturedPayment("sim_pay_" + UUID.randomUUID(), amount));
    }

    /**
     * Takes every refund, as PROCESSING; the same round of the same refund gets the same refund back. The simulated
     * webhook, or {@link #finishRefund}, says how it ends.
     */
    @Override
    public GatewayRefund refund(String gatewayPaymentId, Money amount, RefundReference reference) {
        return refundsByKey.computeIfAbsent(reference.idempotencyKey(), key -> {
            GatewayRefund refund = new GatewayRefund("sim_refund_" + UUID.randomUUID(),
                    GatewayRefund.Status.PROCESSING, null);
            refunds.put(refund.id(), refund);
            return refund;
        });
    }

    @Override
    public GatewayRefund findRefund(String gatewayRefundId) {
        GatewayRefund refund = refunds.get(gatewayRefundId);
        if (refund == null) {
            throw new GatewayUnavailableException("There is no simulated refund " + gatewayRefundId);
        }
        return refund;
    }

    /** Ends a refund as the customer's bank would: the money arrived, or, with a reason, it did not. */
    public GatewayRefund finishRefund(String gatewayRefundId, String failureReason) {
        GatewayRefund finished = new GatewayRefund(gatewayRefundId,
                failureReason == null ? GatewayRefund.Status.REFUNDED : GatewayRefund.Status.FAILED, failureReason);
        if (refunds.replace(gatewayRefundId, finished) == null) {
            throw new IllegalArgumentException("There is no simulated refund " + gatewayRefundId);
        }
        return finished;
    }
}
