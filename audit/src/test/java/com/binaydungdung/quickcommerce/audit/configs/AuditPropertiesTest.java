package com.binaydungdung.quickcommerce.audit.configs;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AuditPropertiesTest {

    @Test
    void createWhenNothingSetShouldUseDefaults() {
        AuditProperties properties = new AuditProperties(null, null);

        assertThat(properties.keepFor()).isEqualTo(Duration.ofDays(400));
        assertThat(properties.partitions().checkInterval()).isEqualTo(Duration.ofHours(6));
        assertThat(properties.partitions().monthsAhead()).isEqualTo(2);
    }

    @Test
    void createWhenKeepForUnderThirtyDaysShouldThrowException() {
        assertThatThrownBy(() -> new AuditProperties(Duration.ofDays(29), null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("audit.keep-for");
    }

    @Test
    void createWhenPartitionSettingsOutOfRangeShouldThrowException() {
        assertThatThrownBy(() -> new AuditProperties.Partitions(Duration.ZERO, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AuditProperties.Partitions(null, 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AuditProperties.Partitions(null, 13))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
