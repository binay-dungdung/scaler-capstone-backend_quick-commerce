package com.binaydungdung.quickcommerce.delivery;

import com.binaydungdung.quickcommerce.shared.testing.MovableClock;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
class DeliveryTestApplication {

    /** The server defines the app's one Clock. Here it stands still until a test moves it. */
    @Bean
    MovableClock clock() {
        return new MovableClock(TestDelivery.NOW);
    }
}
