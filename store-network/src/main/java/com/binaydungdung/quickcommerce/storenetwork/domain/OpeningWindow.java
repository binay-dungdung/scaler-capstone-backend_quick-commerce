package com.binaydungdung.quickcommerce.storenetwork.domain;

import com.binaydungdung.quickcommerce.storenetwork.api.OpeningHours;
import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Objects;

/**
 * A store's opening hours on one day of the week, in local time. A window whose closing time is not after its
 * opening time ends on the next day, so 06:00 to 02:00 runs past midnight and 00:00 to 00:00 lasts the whole day.
 */
@Embeddable
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class OpeningWindow {

    @Enumerated(EnumType.STRING)
    @Column(name = "day_of_week", nullable = false, length = 9)
    private DayOfWeek day;

    @Column(name = "opens_at", nullable = false)
    private LocalTime opensAt;

    @Column(name = "closes_at", nullable = false)
    private LocalTime closesAt;

    OpeningWindow(DayOfWeek day, LocalTime opensAt, LocalTime closesAt) {
        this.day = Objects.requireNonNull(day, "day must not be null");
        this.opensAt = Objects.requireNonNull(opensAt, "opensAt must not be null");
        this.closesAt = Objects.requireNonNull(closesAt, "closesAt must not be null");
    }

    static OpeningWindow from(OpeningHours hours) {
        return new OpeningWindow(hours.day(), hours.opensAt(), hours.closesAt());
    }

    OpeningHours toOpeningHours() {
        return new OpeningHours(day, opensAt, closesAt);
    }

    /**
     * True if the store is open at this local time. A window that started yesterday and runs past midnight counts
     * too.
     */
    boolean isOpenAt(LocalDateTime localTime) {
        LocalDate today = localTime.toLocalDate();
        return covers(today, localTime) || covers(today.minusDays(1), localTime);
    }

    /** When this window opens on the given date, or null if the date is another day of the week. */
    LocalDateTime opensOn(LocalDate date) {
        return date.getDayOfWeek() == day ? date.atTime(opensAt) : null;
    }

    private boolean covers(LocalDate date, LocalDateTime localTime) {
        LocalDateTime opens = opensOn(date);
        if (opens == null) {
            return false;
        }
        LocalDateTime closes = closesAt.isAfter(opensAt) ? date.atTime(closesAt) : date.plusDays(1).atTime(closesAt);
        return !localTime.isBefore(opens) && localTime.isBefore(closes);
    }
}