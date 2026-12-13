package com.binaydungdung.quickcommerce.cart.configs;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CartPropertiesTest {

    @Test
    void createWhenUnsetShouldKeepCartsThirtyDaysAndCleanUpHourly() {
        CartProperties.Cleanup cleanup = new CartProperties(null).cleanup();

        assertThat(cleanup.interval()).isEqualTo(Duration.ofHours(1));
        assertThat(cleanup.keepFor()).isEqualTo(Duration.ofDays(30));
        assertThat(cleanup.batchSize()).isEqualTo(1000);
    }

    @Test
    void createWhenValuesAreInvalidShouldThrowException() {
        assertThatThrownBy(() -> new CartProperties.Cleanup(Duration.ZERO, null, null))
                .hasMessageContaining("cart.cleanup.interval");
        assertThatThrownBy(() -> new CartProperties.Cleanup(null, Duration.ofHours(23), null))
                .hasMessageContaining("cart.cleanup.keep-for");
        assertThatThrownBy(() -> new CartProperties.Cleanup(null, null, 0))
                .hasMessageContaining("cart.cleanup.batch-size");
    }
}