package com.binaydungdung.quickcommerce.payment.configs;

import com.binaydungdung.quickcommerce.payment.api.GatewayName;
import com.binaydungdung.quickcommerce.payment.gateways.GatewayCircuitBreaker;
import com.binaydungdung.quickcommerce.payment.gateways.PaymentGateway;
import com.binaydungdung.quickcommerce.payment.gateways.PaymentGateways;
import com.binaydungdung.quickcommerce.payment.gateways.SimulatedPaymentGateway;
import com.binaydungdung.quickcommerce.payment.gateways.razorpay.RazorpayPaymentGateway;
import com.binaydungdung.quickcommerce.payment.gateways.stripe.StripePaymentGateway;
import com.binaydungdung.quickcommerce.payment.security.RazorpayWebhookSignature;
import com.binaydungdung.quickcommerce.payment.security.SimulatedWebhookSignature;
import com.binaydungdung.quickcommerce.payment.security.StripeWebhookSignature;
import com.binaydungdung.quickcommerce.payment.services.DefaultPaymentService;
import com.binaydungdung.quickcommerce.payment.services.DefaultRefundService;
import com.binaydungdung.quickcommerce.payment.services.GatewayEventCleanup;
import com.binaydungdung.quickcommerce.payment.services.GatewayOrderCloser;
import com.binaydungdung.quickcommerce.payment.services.PaymentExpiry;
import com.binaydungdung.quickcommerce.payment.services.RefundSender;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

import java.time.Clock;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * A gateway's beans exist only while its enabled flag, such as payment.razorpay.enabled, is true. Its webhook
 * controller has the same condition, so a gateway that is turned off has no webhook path anybody could call.
 */
@Configuration
@EnableConfigurationProperties({PaymentProperties.class, RefundProperties.class,
        GatewayOrderClosingProperties.class, GatewayEventCleanupProperties.class})
public class PaymentConfiguration {

    public static final String SIMULATED_ENABLED = "payment.simulated.enabled";
    public static final String RAZORPAY_ENABLED = "payment.razorpay.enabled";
    public static final String STRIPE_ENABLED = "payment.stripe.enabled";

    /**
     * Each gateway that is turned on gets a circuit breaker, and the gauge payment.gateway.circuit_open shows 1 while
     * it refuses calls.
     */
    @Bean
    PaymentGateways paymentGateways(List<PaymentGateway> gateways, PaymentProperties properties, Clock clock,
                                    MeterRegistry meters) {
        PaymentProperties.CircuitBreaker settings = properties.circuitBreaker();
        Map<GatewayName, GatewayCircuitBreaker> breakers = new EnumMap<>(GatewayName.class);
        for (GatewayName name : GatewayName.values()) {
            if (properties.isTurnedOn(name)) {
                GatewayCircuitBreaker breaker = new GatewayCircuitBreaker(name, settings.failuresToOpen(),
                        settings.openFor(), clock);
                Gauge.builder("payment.gateway.circuit_open", breaker, b -> b.refusesCalls() ? 1 : 0)
                        .description("1 while calls to the gateway are refused because it kept failing")
                        .tag("gateway", name.name())
                        .register(meters);
                breakers.put(name, breaker);
            }
        }
        return new PaymentGateways(gateways, properties.gatewaysForNewPayments(), breakers);
    }

    @Bean
    @ConditionalOnProperty(name = SIMULATED_ENABLED, havingValue = "true")
    SimulatedPaymentGateway simulatedPaymentGateway() {
        return new SimulatedPaymentGateway();
    }

    @Bean
    @ConditionalOnProperty(name = SIMULATED_ENABLED, havingValue = "true")
    SimulatedWebhookSignature simulatedWebhookSignature(PaymentProperties properties, Clock clock) {
        return new SimulatedWebhookSignature(properties.simulated().webhookSecret(),
                properties.simulated().webhookTolerance(), clock);
    }

    @Bean
    @ConditionalOnProperty(name = RAZORPAY_ENABLED, havingValue = "true")
    RazorpayPaymentGateway razorpayPaymentGateway(RestClient.Builder builder, PaymentProperties properties) {
        PaymentProperties.Razorpay razorpay = properties.razorpay();
        return RazorpayPaymentGateway.create(builder, razorpay.baseUrl().toString(), razorpay.keyId(),
                razorpay.keySecret(), razorpay.connectTimeout(), razorpay.readTimeout());
    }

    @Bean
    @ConditionalOnProperty(name = RAZORPAY_ENABLED, havingValue = "true")
    RazorpayWebhookSignature razorpayWebhookSignature(PaymentProperties properties) {
        return new RazorpayWebhookSignature(properties.razorpay().webhookSecret());
    }

    @Bean
    @ConditionalOnProperty(name = STRIPE_ENABLED, havingValue = "true")
    StripePaymentGateway stripePaymentGateway(RestClient.Builder builder, PaymentProperties properties) {
        PaymentProperties.Stripe stripe = properties.stripe();
        return StripePaymentGateway.create(builder, stripe.baseUrl().toString(), stripe.secretKey(),
                stripe.apiVersion(), stripe.connectTimeout(), stripe.readTimeout());
    }

    @Bean
    @ConditionalOnProperty(name = STRIPE_ENABLED, havingValue = "true")
    StripeWebhookSignature stripeWebhookSignature(PaymentProperties properties, Clock clock) {
        return new StripeWebhookSignature(properties.stripe().webhookSecret(), properties.stripe().webhookTolerance(),
                clock);
    }

    /** Runs on a schedule only where scheduling is turned on, which is the server. */
    @Bean
    PaymentExpiry paymentExpiry(DefaultPaymentService payments, PaymentProperties properties, MeterRegistry meters) {
        return new PaymentExpiry(payments, properties.expiry().batchSize(), meters);
    }

    /** Runs on a schedule only where scheduling is turned on, which is the server. */
    @Bean
    RefundSender refundSender(DefaultRefundService refunds, PaymentGateways gateways, RefundProperties properties) {
        return new RefundSender(refunds, gateways, properties.batchSize());
    }

    /** Runs on a schedule only where scheduling is turned on, which is the server. */
    @Bean
    GatewayOrderCloser gatewayOrderCloser(DefaultPaymentService payments, PaymentGateways gateways,
                                          GatewayOrderClosingProperties properties, Clock clock,
                                          MeterRegistry meters) {
        return new GatewayOrderCloser(payments, gateways, properties.batchSize(), properties.stopAfter(), clock,
                meters);
    }

    /** Runs on a schedule only where scheduling is turned on, which is the server. */
    @Bean
    GatewayEventCleanup gatewayEventCleanup(DefaultPaymentService payments, GatewayEventCleanupProperties properties,
                                            Clock clock) {
        return new GatewayEventCleanup(payments, properties.keepFor(), properties.batchSize(), clock);
    }
}
