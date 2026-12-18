package com.binaydungdung.quickcommerce.cart;

import com.binaydungdung.quickcommerce.shared.testing.MovableClock;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.context.annotation.Bean;

/**
 * A test component, so the scan of another app skips it when an IDE puts this module's test classes on that app's
 * classpath (Maven shares only the testing package).
 */
@TestComponent
@SpringBootApplication
class CartTestApplication {

    /** The server defines the app's one Clock. Here it stands still until a test moves it. */
    @Bean
    MovableClock clock() {
        return new MovableClock(TestCart.NOW);
    }
}