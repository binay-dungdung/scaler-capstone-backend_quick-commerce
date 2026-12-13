package com.binaydungdung.quickcommerce.payment.gateways;

import com.binaydungdung.quickcommerce.payment.api.GatewayName;
import com.binaydungdung.quickcommerce.payment.api.PaymentId;
import com.binaydungdung.quickcommerce.shared.domain.money.Money;

import java.util.Optional;

/** A gateway whose every network call goes through its circuit breaker. */
class GuardedPaymentGateway implements PaymentGateway {

    private final PaymentGateway gateway;
    private final GatewayCircuitBreaker breaker;

    GuardedPaymentGateway(PaymentGateway gateway, GatewayCircuitBreaker breaker) {
        this.gateway = gateway;
        this.breaker = breaker;
    }

    @Override
    public GatewayName name() {
        return gateway.name();
    }

    @Override
    public GatewayOrder createOrder(PaymentId paymentId, Money amount) {
        return breaker.call(() -> gateway.createOrder(paymentId, amount));
    }

    @Override
    public Optional<GatewayOrder> findOrder(PaymentId paymentId) {
        return breaker.call(() -> gateway.findOrder(paymentId));
    }

    @Override
    public void closeOrder(String gatewayOrderId) {
        breaker.call(() -> {
            gateway.closeOrder(gatewayOrderId);
            return null;
        });
    }

    @Override
    public Optional<CapturedPayment> findCapturedPayment(String gatewayOrderId) {
        return breaker.call(() -> gateway.findCapturedPayment(gatewayOrderId));
    }

    @Override
    public GatewayRefund refund(String gatewayPaymentId, Money amount, RefundReference reference) {
        return breaker.call(() -> gateway.refund(gatewayPaymentId, amount, reference));
    }

    @Override
    public GatewayRefund findRefund(String gatewayRefundId) {
        return breaker.call(() -> gateway.findRefund(gatewayRefundId));
    }
}
