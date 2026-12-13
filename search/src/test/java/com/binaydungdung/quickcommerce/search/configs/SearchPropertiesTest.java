package com.binaydungdung.quickcommerce.search.configs;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SearchPropertiesTest {

    @Test
    void createWhenNothingIsSetShouldUseDefaults() {
        SearchProperties properties = new SearchProperties(null, null, null);

        assertThat(properties.index().enabled()).isFalse();
        assertThat(properties.index().name()).isEqualTo("products");
        assertThat(properties.index().shards()).isEqualTo(1);
        assertThat(properties.index().replicas()).isEqualTo(1);
        assertThat(properties.index().checkInterval()).isEqualTo(Duration.ofSeconds(30));
        assertThat(properties.rebuild().batchSize()).isEqualTo(500);
        assertThat(properties.rebuild().leaseFor()).isEqualTo(Duration.ofMinutes(2));
        assertThat(properties.pauseAfterFailure()).isEqualTo(Duration.ofSeconds(10));
    }

    @Test
    void createWhenIndexNameIsNotLowerCaseShouldThrowException() {
        assertThatThrownBy(() -> new SearchProperties.Index(true, "Products", null, null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("search.index.name");
    }

    @Test
    void createWhenReplicasAreNegativeShouldThrowException() {
        assertThatThrownBy(() -> new SearchProperties.Index(true, null, null, -1, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("replicas");
    }

    @Test
    void createWhenBatchSizeIsTooBigShouldThrowException() {
        assertThatThrownBy(() -> new SearchProperties.Rebuild(5001, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("batch-size");
    }

    @Test
    void createWhenPauseIsZeroShouldThrowException() {
        assertThatThrownBy(() -> new SearchProperties(null, null, Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("pause-after-failure");
    }
}
