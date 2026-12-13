package com.binaydungdung.quickcommerce.shared.domain.geo;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class GeoMathTest {

    @Test
    void distanceMetersWhenSamePointShouldReturnZero() {
        GeoPoint store = new GeoPoint(12.9716, 77.5946);

        assertThat(GeoMath.distanceMeters(store, store)).isZero();
    }

    @Test
    void distanceMetersWhenMgRoadToKoramangalaShouldReturnAboutFiveKilometres() {
        GeoPoint mgRoad = new GeoPoint(12.9758, 77.6045);
        GeoPoint koramangala = new GeoPoint(12.9352, 77.6245);

        assertThat(GeoMath.distanceMeters(mgRoad, koramangala)).isCloseTo(5008.0, within(50.0));
    }

    @Test
    void distanceMetersShouldBeSameInBothDirections() {
        GeoPoint bengaluru = new GeoPoint(12.9716, 77.5946);
        GeoPoint chennai = new GeoPoint(13.0827, 80.2707);

        assertThat(GeoMath.distanceMeters(bengaluru, chennai))
                .isEqualTo(GeoMath.distanceMeters(chennai, bengaluru));
    }
}