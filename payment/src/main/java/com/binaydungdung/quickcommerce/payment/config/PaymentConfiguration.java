package com.binaydungdung.quickcommerce.payment.config;

import com.binaydungdung.quickcommerce.payment.gateway.PaymentGateway;
import com.binaydungdung.quickcommerce.payment.gateway.PaymentGateways;
import com.binaydungdung.quickcommerce.payment.gateway.SimulatedPaymentGateway;
import com.binaydungdung.quickcommerce.payment.gateway.razorpay.RazorpayPaymentGateway;
import com.binaydungdung.quickcommerce.payment.gateway.stripe.StripePaymentGateway;
import com.binaydungdung.quickcommerce.payment.security.RazorpayWebhookSignature;
import com.binaydungdung.quickcommerce.payment.security.SimulatedWebhookSignature;
import com.binaydungdung.quickcommerce.payment.security.StripeWebhookSignature;
import com.binaydungdung.quickcommerce.payment.service.DefaultPaymentService;
import com.binaydungdung.quickcommerce.payment.service.PaymentExpiry;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

import java.time.Clock;
import java.util.List;

/**
 * A gateway's beans exist only while its enabled flag, such as payment.razorpay.enabled, is true. Its webhook
 * controller has the same condition, so a gateway that is turned off has no webhook path anybody could call.
 */
@Configuration
@EnableConfigurationProperties(PaymentProperties.class)
public class PaymentConfiguration {

    public static final String SIMULATED_ENABLED = "payment.simulated.enabled";
    public static final String RAZORPAY_ENABLED = "payment.razorpay.enabled";
    public static final String STRIPE_ENABLED = "payment.stripe.enabled";

    @Bean
    PaymentGateways paymentGateways(List<PaymentGateway> gateways, PaymentProperties properties) {
        return new PaymentGateways(gateways, properties.newPaymentsGateway());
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
}