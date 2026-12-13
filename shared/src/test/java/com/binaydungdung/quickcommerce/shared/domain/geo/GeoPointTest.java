package com.binaydungdung.quickcommerce.shared.domain.geo;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GeoPointTest {

    @Test
    void createWhenAtEdgesOfRangeShouldSucceed() {
        assertThatCode(() -> new GeoPoint(-90.0, 180.0)).doesNotThrowAnyException();
    }

    @Test
    void createWhenLatitudePastNorthPoleShouldThrowException() {
        assertThatThrownBy(() -> new GeoPoint(90.1, 77.59))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void createWhenLongitudeOutOfRangeShouldThrowException() {
        assertThatThrownBy(() -> new GeoPoint(12.97, 180.5))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void createWhenCoordinateIsNaNShouldThrowException() {
        assertThatThrownBy(() -> new GeoPoint(Double.NaN, 77.59))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new GeoPoint(12.97, Double.NaN))
                .isInstanceOf(IllegalArgumentException.class);
    }
}