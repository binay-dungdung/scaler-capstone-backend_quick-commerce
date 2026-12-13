package com.binaydungdung.quickcommerce.payment.configs;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GatewayOrderClosingPropertiesTest {

    @Test
    void createWhenUnsetShouldUseDefaults() {
        GatewayOrderClosingProperties properties = new GatewayOrderClosingProperties(null, null, null);

        assertThat(properties.interval()).isEqualTo(Duration.ofSeconds(30));
        assertThat(properties.batchSize()).isEqualTo(100);
        assertThat(properties.stopAfter()).isEqualTo(Duration.ofHours(24));
    }

    @Test
    void createWhenValuesAreInvalidShouldThrowException() {
        assertThatThrownBy(() -> new GatewayOrderClosingProperties(Duration.ZERO, null, null))
                .hasMessageContaining("payment.gateway-order-closing.interval");
        assertThatThrownBy(() -> new GatewayOrderClosingProperties(null, 0, null))
                .hasMessageContaining("payment.gateway-order-closing.batch-size");
        assertThatThrownBy(() -> new GatewayOrderClosingProperties(null, 501, null))
                .hasMessageContaining("payment.gateway-order-closing.batch-size");
        assertThatThrownBy(() -> new GatewayOrderClosingProperties(null, null, Duration.ofMinutes(59)))
                .hasMessageContaining("payment.gateway-order-closing.stop-after");
        assertThatThrownBy(() -> new GatewayOrderClosingProperties(null, null, Duration.ofDays(8)))
                .hasMessageContaining("payment.gateway-order-closing.stop-after");
    }
}
