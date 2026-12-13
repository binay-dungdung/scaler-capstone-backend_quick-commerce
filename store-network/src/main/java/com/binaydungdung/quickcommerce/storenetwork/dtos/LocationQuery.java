package com.binaydungdung.quickcommerce.storenetwork.dtos;

import com.binaydungdung.quickcommerce.shared.domain.geo.GeoPoint;
import io.swagger.v3.oas.annotations.Parameter;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;

/** Query parameters of a location. A missing, non-numeric or out-of-range value gets 400 VALIDATION_FAILED. */
public record LocationQuery(
        @Parameter(required = true, example = "12.9352")
        @NotNull @DecimalMin("-90.0") @DecimalMax("90.0") Double latitude,
        @Parameter(required = true, example = "77.6245")
        @NotNull @DecimalMin("-180.0") @DecimalMax("180.0") Double longitude
) {

    public GeoPoint toGeoPoint() {
        return new GeoPoint(latitude, longitude);
    }
}