package com.binaydungdung.quickcommerce.cart.configs;

import com.binaydungdung.quickcommerce.cart.services.CartCleanup;
import com.binaydungdung.quickcommerce.cart.services.DefaultCartService;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration
@EnableConfigurationProperties(CartProperties.class)
public class CartConfiguration {

    /** Runs on a schedule only where scheduling is turned on, which is the server. */
    @Bean
    CartCleanup cartCleanup(DefaultCartService carts, CartProperties properties, Clock clock) {
        return new CartCleanup(carts, properties.cleanup().keepFor(), properties.cleanup().batchSize(), clock);
    }
}