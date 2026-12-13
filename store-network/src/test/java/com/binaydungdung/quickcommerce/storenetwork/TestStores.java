package com.binaydungdung.quickcommerce.storenetwork;

import com.binaydungdung.quickcommerce.shared.domain.geo.GeoPoint;
import com.binaydungdung.quickcommerce.storenetwork.api.OpeningHours;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;

/** Places and hours shared by the store-network tests. Bengaluru is in Asia/Kolkata, UTC+05:30, with no summer time. */
public final class TestStores {

    public static final ZoneId KOLKATA = ZoneId.of("Asia/Kolkata");
    public static final GeoPoint KORAMANGALA = new GeoPoint(12.9352, 77.6245);
    public static final GeoPoint INDIRANAGAR = new GeoPoint(12.9719, 77.6412);
    public static final GeoPoint MYSURU = new GeoPoint(12.2958, 76.6394);

    private TestStores() {
    }

    /** The same hours on every day of the week. */
    public static List<OpeningHours> everyDay(String opensAt, String closesAt) {
        return Arrays.stream(DayOfWeek.values())
                .map(day -> new OpeningHours(day, LocalTime.parse(opensAt), LocalTime.parse(closesAt)))
                .toList();
    }

    /** A point the given number of meters north of another, which is exact enough for these tests. */
    public static GeoPoint north(GeoPoint from, double meters) {
        return new GeoPoint(from.latitude() + meters / 111_195.0, from.longitude());
    }
}