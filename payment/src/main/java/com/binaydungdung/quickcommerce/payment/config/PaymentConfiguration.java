package com.binaydungdung.quickcommerce.payment.config;

import com.binaydungdung.quickcommerce.payment.gateway.PaymentGateway;
import com.binaydungdung.quickcommerce.payment.gateway.SimulatedPaymentGateway;
import com.binaydungdung.quickcommerce.payment.security.WebhookSignature;
import com.binaydungdung.quickcommerce.payment.service.DefaultPaymentService;
import com.binaydungdung.quickcommerce.payment.service.PaymentExpiry;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration
@EnableConfigurationProperties(PaymentProperties.class)
public class PaymentConfiguration {

    /** The only gateway for now. A real gateway's client will be chosen here by configuration. */
    @Bean
    PaymentGateway paymentGateway() {
        return new SimulatedPaymentGateway();
    }

    @Bean
    WebhookSignature webhookSignature(PaymentProperties properties, Clock clock) {
        return new WebhookSignature(properties.gateway().webhookSecret(), properties.gateway().webhookTolerance(),
                clock);
    }

    /** Runs on a schedule only where scheduling is turned on, which is the server. */
    @Bean
    PaymentExpiry paymentExpiry(DefaultPaymentService payments, PaymentProperties properties, MeterRegistry meters) {
        return new PaymentExpiry(payments, properties.expiry().batchSize(), meters);
    }
}