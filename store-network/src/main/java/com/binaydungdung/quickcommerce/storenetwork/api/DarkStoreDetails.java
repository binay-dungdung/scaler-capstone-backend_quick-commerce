package com.binaydungdung.quickcommerce.storenetwork.api;

import com.binaydungdung.quickcommerce.shared.domain.geo.GeoPoint;

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

/** Opening hours are sorted from Monday to Sunday. */
public record DarkStoreDetails(
        StoreId id,
        String name,
        String address,
        GeoPoint location,
        int serviceRadiusMeters,
        ZoneId timeZone,
        StoreStatus status,
        List<OpeningHours> openingHours,
        Instant createdAt
) {
}