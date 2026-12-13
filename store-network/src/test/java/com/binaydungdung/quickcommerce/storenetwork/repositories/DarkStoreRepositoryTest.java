package com.binaydungdung.quickcommerce.storenetwork.repositories;

import com.binaydungdung.quickcommerce.shared.domain.geo.GeoPoint;
import com.binaydungdung.quickcommerce.shared.testing.TestPostgres;
import com.binaydungdung.quickcommerce.storenetwork.models.DarkStore;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.time.Instant;
import java.time.ZoneId;
import java.util.UUID;

import static com.binaydungdung.quickcommerce.storenetwork.TestStores.INDIRANAGAR;
import static com.binaydungdung.quickcommerce.storenetwork.TestStores.KOLKATA;
import static com.binaydungdung.quickcommerce.storenetwork.TestStores.KORAMANGALA;
import static com.binaydungdung.quickcommerce.storenetwork.TestStores.MYSURU;
import static com.binaydungdung.quickcommerce.storenetwork.TestStores.everyDay;
import static com.binaydungdung.quickcommerce.storenetwork.TestStores.north;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class DarkStoreRepositoryTest {

    private static final Instant NOW = Instant.parse("2026-12-02T04:30:00Z");

    @Autowired
    private DarkStoreRepository repository;
    @Autowired
    private EntityManager entityManager;
    @Autowired
    private JdbcTemplate jdbc;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        TestPostgres.register(registry, "storenetwork");
    }

    @Test
    void findByIdShouldReturnStoreWithOpeningHoursAndTimeZone() {
        DarkStore saved = save("Koramangala", KORAMANGALA, 3000);

        DarkStore found = repository.findById(saved.getId()).orElseThrow();
        assertThat(found.getName()).isEqualTo("Koramangala");
        assertThat(found.location()).isEqualTo(KORAMANGALA);
        assertThat(found.getServiceRadiusMeters()).isEqualTo(3000);
        assertThat(found.getTimeZone()).isEqualTo(KOLKATA);
        assertThat(found.getCreatedAt()).isEqualTo(NOW);
        assertThat(found.getOpeningHours()).isEqualTo(everyDay("06:00", "02:00"));
        assertThat(found.isNew()).isFalse();
    }

    @Test
    void findActiveNearShouldReturnStoresInSearchBoxOnce() {
        DarkStore koramangala = save("Koramangala", KORAMANGALA, 3000);
        DarkStore indiranagar = save("Indiranagar", INDIRANAGAR, 3000);
        save("Mysuru", MYSURU, 3000);

        assertThat(repository.findActiveNear(KORAMANGALA, 15_000)).extracting(DarkStore::getId)
                .containsExactlyInAnyOrder(koramangala.getId(), indiranagar.getId());
        assertThat(repository.findActiveNear(KORAMANGALA, 2_000)).extracting(DarkStore::getId)
                .containsExactly(koramangala.getId());
    }

    @Test
    void findActiveNearShouldReachDistanceInEveryDirection() {
        DarkStore north = save("North", north(KORAMANGALA, 14_900), 3000);
        DarkStore east = save("East", new GeoPoint(KORAMANGALA.latitude(), KORAMANGALA.longitude() + 0.137), 3000);

        assertThat(repository.findActiveNear(KORAMANGALA, 15_000)).extracting(DarkStore::getId)
                .containsExactlyInAnyOrder(north.getId(), east.getId());
    }

    @Test
    void findActiveNearWhenStoreInactiveShouldNotReturnIt() {
        DarkStore store = save("Koramangala", KORAMANGALA, 3000);
        jdbc.update("UPDATE storenetwork.dark_stores SET status = 'INACTIVE' WHERE id = ?", store.getId());

        assertThat(repository.findActiveNear(KORAMANGALA, 15_000)).isEmpty();
    }

    @Test
    void findActiveNearWhenNearAntimeridianShouldSearchEveryLongitude() {
        DarkStore fiji = save("Suva", new GeoPoint(-18.1416, 179.99), 3000);

        assertThat(repository.findActiveNear(new GeoPoint(-18.1416, -179.99), 15_000)).extracting(DarkStore::getId)
                .containsExactly(fiji.getId());
    }

    @Test
    void saveWhenRadiusOutsideLimitsShouldBeRejectedByDatabase() {
        DarkStore store = save("Koramangala", KORAMANGALA, 3000);

        assertThatThrownBy(() -> jdbc.update(
                "UPDATE storenetwork.dark_stores SET service_radius_meters = 20000 WHERE id = ?", store.getId()))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void saveWhenTwoWindowsOnOneDayShouldBeRejectedByDatabase() {
        DarkStore store = save("Koramangala", KORAMANGALA, 3000);

        assertThatThrownBy(() -> jdbc.update("""
                INSERT INTO storenetwork.dark_store_opening_hours (store_id, day_of_week, opens_at, closes_at)
                VALUES (?, 'MONDAY', '10:00', '11:00')""", store.getId()))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void findByIdWhenUnknownShouldReturnEmpty() {
        assertThat(repository.findById(UUID.randomUUID())).isEmpty();
    }

    private DarkStore save(String name, GeoPoint location, int radius) {
        DarkStore store = DarkStore.create(name, name + " Main Road", location, radius, ZoneId.of("Asia/Kolkata"),
                everyDay("06:00", "02:00"), NOW);
        repository.save(store);
        entityManager.flush();
        entityManager.clear();
        return store;
    }
}