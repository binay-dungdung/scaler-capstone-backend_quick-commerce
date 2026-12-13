package com.binaydungdung.quickcommerce.storenetwork.models;

import com.binaydungdung.quickcommerce.storenetwork.api.OpeningHours;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreStatus;
import org.junit.jupiter.api.Test;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;

import static com.binaydungdung.quickcommerce.storenetwork.TestStores.KOLKATA;
import static com.binaydungdung.quickcommerce.storenetwork.TestStores.KORAMANGALA;
import static com.binaydungdung.quickcommerce.storenetwork.TestStores.everyDay;
import static com.binaydungdung.quickcommerce.storenetwork.TestStores.north;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class DarkStoreTest {

    /** A Wednesday: 10:00 in Bengaluru is 04:30 UTC. */
    private static final Instant WEDNESDAY_10_00_IST = Instant.parse("2026-12-02T04:30:00Z");

    @Test
    void createShouldBeActiveAndKeepGivenValues() {
        DarkStore store = store(3000, everyDay("06:00", "23:00"));

        assertThat(store.getId()).isNotNull();
        assertThat(store.getName()).isEqualTo("Koramangala 5th Block");
        assertThat(store.location()).isEqualTo(KORAMANGALA);
        assertThat(store.getServiceRadiusMeters()).isEqualTo(3000);
        assertThat(store.getTimeZone()).isEqualTo(KOLKATA);
        assertThat(store.getStatus()).isEqualTo(StoreStatus.ACTIVE);
        assertThat(store.isActive()).isTrue();
        assertThat(store.getCreatedAt()).isEqualTo(WEDNESDAY_10_00_IST);
        assertThat(store.isNew()).isTrue();
    }

    @Test
    void createShouldTrimNameAndAddressAndRefuseBlank() {
        DarkStore store = DarkStore.create("  Koramangala  ", " 80 Feet Road ", KORAMANGALA, 3000, KOLKATA,
                everyDay("06:00", "23:00"), WEDNESDAY_10_00_IST);

        assertThat(store.getName()).isEqualTo("Koramangala");
        assertThat(store.getAddress()).isEqualTo("80 Feet Road");
        assertThatIllegalArgumentException().isThrownBy(() -> DarkStore.create(" ", "80 Feet Road", KORAMANGALA,
                3000, KOLKATA, everyDay("06:00", "23:00"), WEDNESDAY_10_00_IST));
    }

    @Test
    void createWhenRadiusOutside100MetersTo15KilometersShouldThrowException() {
        assertThat(store(100, everyDay("06:00", "23:00")).getServiceRadiusMeters()).isEqualTo(100);
        assertThat(store(15_000, everyDay("06:00", "23:00")).getServiceRadiusMeters()).isEqualTo(15_000);
        assertThatIllegalArgumentException().isThrownBy(() -> store(99, everyDay("06:00", "23:00")));
        assertThatIllegalArgumentException().isThrownBy(() -> store(15_001, everyDay("06:00", "23:00")));
    }

    @Test
    void createWhenNoOpeningHoursOrDayRepeatsShouldThrowException() {
        assertThatIllegalArgumentException().isThrownBy(() -> store(3000, List.of()));
        assertThatIllegalArgumentException().isThrownBy(() -> store(3000, List.of(
                hours(DayOfWeek.MONDAY, "06:00", "12:00"),
                hours(DayOfWeek.MONDAY, "14:00", "23:00"))));
    }

    @Test
    void getOpeningHoursShouldListMondayToSunday() {
        DarkStore store = store(3000, List.of(
                hours(DayOfWeek.SUNDAY, "08:00", "22:00"),
                hours(DayOfWeek.MONDAY, "06:00", "23:00")));

        assertThat(store.getOpeningHours()).extracting(OpeningHours::day)
                .containsExactly(DayOfWeek.MONDAY, DayOfWeek.SUNDAY);
    }

    @Test
    void coversShouldBeTrueOnlyWithinServiceRadius() {
        DarkStore store = store(3000, everyDay("06:00", "23:00"));

        assertThat(store.covers(KORAMANGALA)).isTrue();
        assertThat(store.covers(north(KORAMANGALA, 2990))).isTrue();
        assertThat(store.covers(north(KORAMANGALA, 3010))).isFalse();
    }

    @Test
    void isOpenAtShouldBeTrueFromOpeningUntilJustBeforeClosingInStoreTimeZone() {
        DarkStore store = store(3000, everyDay("06:00", "23:00"));

        assertThat(store.isOpenAt(ist("2026-12-02T05:59:59"))).isFalse();
        assertThat(store.isOpenAt(ist("2026-12-02T06:00:00"))).isTrue();
        assertThat(store.isOpenAt(ist("2026-12-02T22:59:59"))).isTrue();
        assertThat(store.isOpenAt(ist("2026-12-02T23:00:00"))).isFalse();
    }

    @Test
    void isOpenAtWhenTimeZonesDifferShouldDependOnStoreTimeZone() {
        DarkStore bengaluru = store(3000, everyDay("06:00", "23:00"));
        DarkStore london = DarkStore.create("London", "Old Street", KORAMANGALA, 3000, ZoneId.of("Europe/London"),
                everyDay("06:00", "23:00"), WEDNESDAY_10_00_IST);

        assertThat(bengaluru.isOpenAt(WEDNESDAY_10_00_IST)).isTrue();
        assertThat(london.isOpenAt(WEDNESDAY_10_00_IST)).isFalse();
    }

    @Test
    void isOpenAtWhenClosingAfterMidnightShouldStayOpenIntoNextDay() {
        DarkStore store = store(3000, List.of(hours(DayOfWeek.WEDNESDAY, "18:00", "02:00")));

        assertThat(store.isOpenAt(ist("2026-12-02T17:59:59"))).isFalse();
        assertThat(store.isOpenAt(ist("2026-12-02T23:30:00"))).isTrue();
        assertThat(store.isOpenAt(ist("2026-12-03T01:59:59"))).isTrue();
        assertThat(store.isOpenAt(ist("2026-12-03T02:00:00"))).isFalse();
        assertThat(store.isOpenAt(ist("2026-12-03T18:30:00"))).as("Thursday has no hours").isFalse();
    }

    @Test
    void isOpenAtWhenMidnightToMidnightShouldBeOpenAllDay() {
        DarkStore store = store(3000, List.of(hours(DayOfWeek.WEDNESDAY, "00:00", "00:00")));

        assertThat(store.isOpenAt(ist("2026-12-01T23:59:59"))).isFalse();
        assertThat(store.isOpenAt(ist("2026-12-02T00:00:00"))).isTrue();
        assertThat(store.isOpenAt(ist("2026-12-02T23:59:59"))).isTrue();
        assertThat(store.isOpenAt(ist("2026-12-03T00:00:00"))).isFalse();
    }

    @Test
    void isOpenAtWhenDayHasNoHoursShouldBeFalse() {
        DarkStore store = store(3000, List.of(hours(DayOfWeek.MONDAY, "06:00", "23:00")));

        assertThat(store.isOpenAt(WEDNESDAY_10_00_IST)).isFalse();
    }

    @Test
    void nextOpeningAfterWhenNotOpenedYetShouldReturnSameDay() {
        DarkStore store = store(3000, everyDay("06:00", "23:00"));

        assertThat(store.nextOpeningAfter(ist("2026-12-02T05:00:00"))).contains(ist("2026-12-02T06:00:00"));
    }

    @Test
    void nextOpeningAfterWhenClosedShouldReturnNextDayWithHours() {
        DarkStore store = store(3000, List.of(
                hours(DayOfWeek.WEDNESDAY, "06:00", "23:00"),
                hours(DayOfWeek.SATURDAY, "08:00", "20:00")));

        assertThat(store.nextOpeningAfter(ist("2026-12-02T23:30:00"))).contains(ist("2026-12-05T08:00:00"));
    }

    @Test
    void nextOpeningAfterWhenOnlyOneDayHasHoursShouldReturnAWeekLater() {
        DarkStore store = store(3000, List.of(hours(DayOfWeek.WEDNESDAY, "06:00", "08:00")));

        assertThat(store.nextOpeningAfter(ist("2026-12-02T09:00:00"))).contains(ist("2026-12-09T06:00:00"));
    }

    private static DarkStore store(int serviceRadiusMeters, List<OpeningHours> openingHours) {
        return DarkStore.create("Koramangala 5th Block", "80 Feet Road, Koramangala, Bengaluru", KORAMANGALA,
                serviceRadiusMeters, KOLKATA, openingHours, WEDNESDAY_10_00_IST);
    }

    private static OpeningHours hours(DayOfWeek day, String opensAt, String closesAt) {
        return new OpeningHours(day, LocalTime.parse(opensAt), LocalTime.parse(closesAt));
    }

    /** A local time in Bengaluru as an instant. */
    private static Instant ist(String localDateTime) {
        return LocalDateTime.parse(localDateTime).atZone(KOLKATA).toInstant();
    }
}