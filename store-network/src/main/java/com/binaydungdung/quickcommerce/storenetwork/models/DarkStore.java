package com.binaydungdung.quickcommerce.storenetwork.models;

import com.binaydungdung.quickcommerce.shared.domain.geo.GeoMath;
import com.binaydungdung.quickcommerce.shared.domain.geo.GeoPoint;
import com.binaydungdung.quickcommerce.shared.persistence.NewEntityTracking;
import com.binaydungdung.quickcommerce.storenetwork.api.OpeningHours;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreStatus;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * A dark store: a store that customers never visit, which holds stock and delivers to every location within its
 * service radius. Opening hours are in the store's own time zone, so a store keeps its local hours whatever the
 * server's time zone is.
 */
@Entity
@Table(schema = "storenetwork", name = "dark_stores")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class DarkStore extends NewEntityTracking {

    public static final int MIN_SERVICE_RADIUS_METERS = 100;
    public static final int MAX_SERVICE_RADIUS_METERS = 15_000;

    @Id
    private UUID id;

    @Column(nullable = false, length = 100)
    private String name;

    @Column(nullable = false, length = 300)
    private String address;

    @Column(nullable = false)
    private double latitude;

    @Column(nullable = false)
    private double longitude;

    @Column(name = "service_radius_meters", nullable = false)
    private int serviceRadiusMeters;

    @Convert(converter = ZoneIdConverter.class)
    @Column(name = "time_zone", nullable = false, length = 64)
    private ZoneId timeZone;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private StoreStatus status;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @ElementCollection
    @CollectionTable(schema = "storenetwork", name = "dark_store_opening_hours",
            joinColumns = @JoinColumn(name = "store_id"))
    private List<OpeningWindow> openingHours = new ArrayList<>();

    private DarkStore(UUID id, String name, String address, GeoPoint location, int serviceRadiusMeters,
                      ZoneId timeZone, List<OpeningWindow> openingHours, Instant createdAt) {
        this.id = Objects.requireNonNull(id, "id must not be null");
        this.name = requireText(name, "name");
        this.address = requireText(address, "address");
        Objects.requireNonNull(location, "location must not be null");
        this.latitude = location.latitude();
        this.longitude = location.longitude();
        if (serviceRadiusMeters < MIN_SERVICE_RADIUS_METERS || serviceRadiusMeters > MAX_SERVICE_RADIUS_METERS) {
            throw new IllegalArgumentException("serviceRadiusMeters must be between " + MIN_SERVICE_RADIUS_METERS
                    + " and " + MAX_SERVICE_RADIUS_METERS + ", was " + serviceRadiusMeters);
        }
        this.serviceRadiusMeters = serviceRadiusMeters;
        this.timeZone = Objects.requireNonNull(timeZone, "timeZone must not be null");
        this.openingHours = new ArrayList<>(requireOneWindowPerDay(openingHours));
        this.status = StoreStatus.ACTIVE;
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt must not be null");
    }

    public static DarkStore create(String name, String address, GeoPoint location, int serviceRadiusMeters,
                                   ZoneId timeZone, List<OpeningHours> openingHours, Instant now) {
        Objects.requireNonNull(openingHours, "openingHours must not be null");
        return new DarkStore(UUID.randomUUID(), name, address, location, serviceRadiusMeters, timeZone,
                openingHours.stream().map(OpeningWindow::from).toList(), now);
    }

    public GeoPoint location() {
        return new GeoPoint(latitude, longitude);
    }

    public boolean isActive() {
        return status == StoreStatus.ACTIVE;
    }

    /** Straight-line distance from the store to the location, in meters. */
    public double distanceTo(GeoPoint location) {
        return GeoMath.distanceMeters(location(), location);
    }

    /** True if the location is within the service radius. Says nothing about whether the store is active or open. */
    public boolean covers(GeoPoint location) {
        return distanceTo(location) <= serviceRadiusMeters;
    }

    public boolean isOpenAt(Instant instant) {
        LocalDateTime local = LocalDateTime.ofInstant(instant, timeZone);
        return openingHours.stream().anyMatch(window -> window.isOpenAt(local));
    }

    /** The first time after the instant that the store opens, looking up to seven days ahead. */
    public Optional<Instant> nextOpeningAfter(Instant instant) {
        LocalDate today = LocalDate.ofInstant(instant, timeZone);
        return today.datesUntil(today.plusDays(8))
                .flatMap(date -> openingHours.stream().map(window -> window.opensOn(date)))
                .filter(Objects::nonNull)
                .map(opens -> opens.atZone(timeZone).toInstant())
                .filter(opens -> opens.isAfter(instant))
                .min(Comparator.naturalOrder());
    }

    /** Sorted from Monday to Sunday. */
    public List<OpeningHours> getOpeningHours() {
        return openingHours.stream()
                .sorted(Comparator.comparing(OpeningWindow::getDay))
                .map(OpeningWindow::toOpeningHours)
                .toList();
    }

    private static String requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return value.strip();
    }

    private static List<OpeningWindow> requireOneWindowPerDay(List<OpeningWindow> windows) {
        if (windows.isEmpty()) {
            throw new IllegalArgumentException("openingHours must have at least one day");
        }
        Set<DayOfWeek> days = EnumSet.noneOf(DayOfWeek.class);
        for (OpeningWindow window : windows) {
            if (!days.add(window.getDay())) {
                throw new IllegalArgumentException("openingHours has more than one window for " + window.getDay());
            }
        }
        return windows;
    }
}