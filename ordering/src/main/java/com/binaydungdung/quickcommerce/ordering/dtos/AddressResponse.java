package com.binaydungdung.quickcommerce.ordering.dtos;

import com.binaydungdung.quickcommerce.ordering.api.DeliveryAddress;
import io.swagger.v3.oas.annotations.media.Schema;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

public record AddressResponse(
        @Schema(requiredMode = REQUIRED, example = "Flat 4B, 12th Main, Indiranagar, Bengaluru") String address,
        @Schema(requiredMode = REQUIRED, example = "12.9716") double latitude,
        @Schema(requiredMode = REQUIRED, example = "77.6412") double longitude
) {

    public static AddressResponse of(DeliveryAddress address) {
        return new AddressResponse(address.text(), address.location().latitude(), address.location().longitude());
    }
}