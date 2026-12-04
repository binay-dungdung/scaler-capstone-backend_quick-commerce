package com.binaydungdung.quickcommerce.inventory.config;

import com.binaydungdung.quickcommerce.inventory.service.DefaultInventoryService;
import com.binaydungdung.quickcommerce.inventory.service.ReservationExpiry;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(InventoryProperties.class)
public class InventoryConfiguration {

    /** Runs on a schedule only where scheduling is turned on, which is the server. */
    @Bean
    ReservationExpiry reservationExpiry(DefaultInventoryService inventory, InventoryProperties properties,
                                        MeterRegistry meters) {
        return new ReservationExpiry(inventory, properties.reservationExpiry().batchSize(), meters);
    }
}