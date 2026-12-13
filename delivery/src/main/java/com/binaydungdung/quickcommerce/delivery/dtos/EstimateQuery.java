package com.binaydungdung.quickcommerce.delivery.dtos;

import com.binaydungdung.quickcommerce.shared.domain.geo.GeoPoint;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;

/** Where the order would go. A missing, non-numeric or out-of-range value gets 400 VALIDATION_FAILED. */
public record EstimateQuery(
        @Parameter(required = true, example = "12.9716")
        @NotNull @DecimalMin("-90.0") @DecimalMax("90.0") Double latitude,
        @Parameter(required = true, example = "77.6412")
        @NotNull @DecimalMin("-180.0") @DecimalMax("180.0") Double longitude
) {

    public GeoPoint toGeoPoint() {
        return new GeoPoint(latitude, longitude);
    }
}
