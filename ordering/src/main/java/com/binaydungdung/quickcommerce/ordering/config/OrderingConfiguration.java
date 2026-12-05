package com.binaydungdung.quickcommerce.ordering.config;

import com.binaydungdung.quickcommerce.ordering.service.CheckoutCleanup;
import com.binaydungdung.quickcommerce.ordering.service.DefaultCheckoutService;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration
@EnableConfigurationProperties(OrderingProperties.class)
public class OrderingConfiguration {

    /** Runs on a schedule only where scheduling is turned on, which is the server. */
    @Bean
    CheckoutCleanup checkoutCleanup(DefaultCheckoutService checkouts, OrderingProperties properties, Clock clock) {
        return new CheckoutCleanup(checkouts, properties.checkoutCleanup().keepFor(),
                properties.checkoutCleanup().batchSize(), clock);
    }
}