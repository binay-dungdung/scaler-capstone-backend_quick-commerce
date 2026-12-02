package com.binaydungdung.quickcommerce.storenetwork.api;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.Objects;

/**
 * When a store is open on one day of the week, in the store's own time zone. If {@code closesAt} is not after
 * {@code opensAt}, the store closes on the next day: 06:00 to 02:00 is open past midnight, and 00:00 to 00:00 is open
 * all day. A day without opening hours is a closed day.
 */
public record OpeningHours(DayOfWeek day, LocalTime opensAt, LocalTime closesAt) {

    public OpeningHours {
        Objects.requireNonNull(day, "day must not be null");
        Objects.requireNonNull(opensAt, "opensAt must not be null");
        Objects.requireNonNull(closesAt, "closesAt must not be null");
    }
}