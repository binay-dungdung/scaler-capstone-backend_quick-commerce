package com.binaydungdung.quickcommerce.shared.web;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CorsPropertiesTest {

    @Test
    void createWhenNothingIsSetShouldAllowNoOriginAndKeepPreflightsForAnHour() {
        CorsProperties properties = new CorsProperties(null, null);

        assertThat(properties.allowedOrigins()).isEmpty();
        assertThat(properties.maxAge()).isEqualTo(Duration.ofHours(1));
    }

    @Test
    void createWhenOriginsHaveSpacesOrBlanksShouldKeepTrimmedOrigins() {
        CorsProperties properties = new CorsProperties(
                List.of(" https://track.binaydungdung.example", "", "http://localhost:5173 "), Duration.ZERO);

        assertThat(properties.allowedOrigins())
                .containsExactly("https://track.binaydungdung.example", "http://localhost:5173");
        assertThat(properties.maxAge()).isZero();
    }

    @Test
    void createWhenOriginIsNotAnExactWebOriginShouldThrowException() {
        for (String origin : List.of("*", "https://*.binaydungdung.example", "https://track.binaydungdung.example/",
                "https://track.binaydungdung.example/app", "https://track.binaydungdung.example?x=1",
                "ftp://track.binaydungdung.example", "track.binaydungdung.example", "https://binay@track.example",
                "https://track binaydungdung.example")) {
            assertThatThrownBy(() -> new CorsProperties(List.of(origin), null))
                    .as(origin)
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("cors.allowed-origins");
        }
    }

    @Test
    void createWhenMaxAgeIsOutOfRangeShouldThrowException() {
        assertThatThrownBy(() -> new CorsProperties(null, Duration.ofSeconds(-1)))
                .hasMessageContaining("cors.max-age");
        assertThatThrownBy(() -> new CorsProperties(null, Duration.ofHours(3)))
                .hasMessageContaining("cors.max-age");
    }
}
