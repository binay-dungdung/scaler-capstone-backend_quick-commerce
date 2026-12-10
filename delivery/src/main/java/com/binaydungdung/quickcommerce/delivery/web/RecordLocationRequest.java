package com.binaydungdung.quickcommerce.delivery.web;

import com.binaydungdung.quickcommerce.shareddomain.geo.GeoPoint;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;

public record RecordLocationRequest(
        @NotNull @DecimalMin("-90.0") @DecimalMax("90.0") Double latitude,
        @NotNull @DecimalMin("-180.0") @DecimalMax("180.0") Double longitude
) {

    GeoPoint toLocation() {
        return new GeoPoint(latitude, longitude);
    }
}
