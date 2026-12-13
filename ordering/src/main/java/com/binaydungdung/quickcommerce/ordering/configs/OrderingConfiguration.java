package com.binaydungdung.quickcommerce.ordering.configs;

import com.binaydungdung.quickcommerce.ordering.repositories.OrderRepository;
import com.binaydungdung.quickcommerce.ordering.services.CheckoutCleanup;
import com.binaydungdung.quickcommerce.ordering.services.ConfirmedOrderBacklog;
import com.binaydungdung.quickcommerce.ordering.services.DefaultCheckoutService;
import io.micrometer.core.instrument.MeterRegistry;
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

    /** Checks on a schedule only where scheduling is turned on, which is the server. */
    @Bean
    ConfirmedOrderBacklog confirmedOrderBacklog(OrderRepository orders, OrderingProperties properties,
                                                MeterRegistry meters, Clock clock) {
        return new ConfirmedOrderBacklog(orders, properties.confirmedBacklog().stuckAfter(), meters, clock);
    }
}