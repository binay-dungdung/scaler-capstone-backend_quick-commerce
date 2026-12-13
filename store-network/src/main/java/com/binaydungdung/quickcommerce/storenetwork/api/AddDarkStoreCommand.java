package com.binaydungdung.quickcommerce.storenetwork.api;

import com.binaydungdung.quickcommerce.shared.domain.geo.GeoPoint;

import java.time.ZoneId;
import java.util.List;

public record AddDarkStoreCommand(
        String name,
        String address,
        GeoPoint location,
        int serviceRadiusMeters,
        ZoneId timeZone,
        List<OpeningHours> openingHours
) {
}