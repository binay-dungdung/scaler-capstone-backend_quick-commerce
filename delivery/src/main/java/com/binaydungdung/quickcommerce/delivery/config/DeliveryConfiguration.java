package com.binaydungdung.quickcommerce.delivery.config;

import com.binaydungdung.quickcommerce.delivery.repository.DeliveryRepository;
import com.binaydungdung.quickcommerce.delivery.repository.RiderRepository;
import com.binaydungdung.quickcommerce.delivery.service.RiderAssigner;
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
                                PlatformTransactionManager transactionManager, Clock clock) {
        return new RiderAssigner(deliveries, riders, transactionManager, clock);
    }
}
