package com.binaydungdung.quickcommerce.delivery.configs;

import com.binaydungdung.quickcommerce.delivery.events.DeliveryEventPublisher;
import com.binaydungdung.quickcommerce.delivery.repositories.DeliveryRepository;
import com.binaydungdung.quickcommerce.delivery.repositories.RiderRepository;
import com.binaydungdung.quickcommerce.delivery.services.RiderAssigner;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Clock;

@Configuration
@EnableConfigurationProperties(DeliveryProperties.class)
public class DeliveryConfiguration {

    /** Runs on a schedule only where scheduling is turned on, which is the server. */
    @Bean
    RiderAssigner riderAssigner(DeliveryRepository deliveries, RiderRepository riders,
                                DeliveryEventPublisher deliveryEvents, PlatformTransactionManager transactionManager,
                                MeterRegistry meters, Clock clock) {
        return new RiderAssigner(deliveries, riders, deliveryEvents, transactionManager, meters, clock);
    }
}
