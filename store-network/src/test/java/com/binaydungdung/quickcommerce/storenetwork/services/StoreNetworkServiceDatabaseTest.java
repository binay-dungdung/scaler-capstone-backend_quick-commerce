package com.binaydungdung.quickcommerce.storenetwork.services;

import com.binaydungdung.quickcommerce.shared.audit.AuditActor;
import com.binaydungdung.quickcommerce.shared.audit.AuditRecorded;
import com.binaydungdung.quickcommerce.shared.audit.AuditTarget;
import com.binaydungdung.quickcommerce.shared.domain.events.DomainEventPublisher;
import com.binaydungdung.quickcommerce.shared.domain.geo.GeoPoint;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import com.binaydungdung.quickcommerce.shared.testing.TestPostgres;
import com.binaydungdung.quickcommerce.storenetwork.api.AddDarkStoreCommand;
import com.binaydungdung.quickcommerce.storenetwork.api.DarkStoreDetails;
import com.binaydungdung.quickcommerce.storenetwork.api.OpeningHours;
import com.binaydungdung.quickcommerce.storenetwork.api.ServiceabilityFailure;
import com.binaydungdung.quickcommerce.storenetwork.api.ServingStore;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreStatus;
import com.binaydungdung.quickcommerce.storenetwork.repositories.DarkStoreRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.binaydungdung.quickcommerce.storenetwork.TestStores.INDIRANAGAR;
import static com.binaydungdung.quickcommerce.storenetwork.TestStores.KOLKATA;
import static com.binaydungdung.quickcommerce.storenetwork.TestStores.KORAMANGALA;
import static com.binaydungdung.quickcommerce.storenetwork.TestStores.MYSURU;
import static com.binaydungdung.quickcommerce.storenetwork.TestStores.everyDay;
import static com.binaydungdung.quickcommerce.storenetwork.TestStores.north;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/** The service on a real database, at 10:00 on a Wednesday in Bengaluru. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class StoreNetworkServiceDatabaseTest {

    private static final Instant WEDNESDAY_10_00_IST = Instant.parse("2026-12-02T04:30:00Z");

    @Autowired
    private DarkStoreRepository repository;
    @Autowired
    private EntityManager entityManager;
    @Autowired
    private JdbcTemplate jdbc;

    private final DomainEventPublisher events = mock(DomainEventPublisher.class);
    private DefaultStoreNetworkService service;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        TestPostgres.register(registry, "storenetwork");
    }

    @BeforeEach
    void setUp() {
        service = new DefaultStoreNetworkService(repository, events, Clock.fixed(WEDNESDAY_10_00_IST, ZoneOffset.UTC));
    }

    @Test
    void addDarkStoreShouldBeReadableBack() {
        DarkStoreDetails added = add("Koramangala", KORAMANGALA, 3000, everyDay("06:00", "02:00"));

        DarkStoreDetails found = service.findDarkStore(added.id()).orElseThrow();
        assertThat(found).isEqualTo(added);
        assertThat(found.status()).isEqualTo(StoreStatus.ACTIVE);
        assertThat(found.createdAt()).isEqualTo(WEDNESDAY_10_00_IST);
        assertThat(found.openingHours()).isEqualTo(everyDay("06:00", "02:00"));
        assertThat(service.findDarkStore(new StoreId(UUID.randomUUID()))).isEmpty();
    }

    @Test
    void addDarkStoreShouldWriteToAuditLog() {
        DarkStoreDetails added = add("Koramangala", KORAMANGALA, 3000, everyDay("06:00", "02:00"));

        ArgumentCaptor<AuditRecorded> record = ArgumentCaptor.forClass(AuditRecorded.class);
        verify(events).publish(record.capture());
        assertThat(record.getValue().action()).isEqualTo("store.added");
        assertThat(record.getValue().actor()).isEqualTo(AuditActor.system());
        assertThat(record.getValue().target()).isEqualTo(AuditTarget.of("store", added.id().value()));
        assertThat(record.getValue().details()).isEqualTo(Map.of("name", "Koramangala"));
        assertThat(record.getValue().occurredAt()).isEqualTo(WEDNESDAY_10_00_IST);
    }

    @Test
    void findServingStoreWhenOpenStoreCoversShouldReturnIt() {
        DarkStoreDetails store = add("Koramangala", KORAMANGALA, 3000, everyDay("06:00", "23:00"));

        assertThat(service.findServingStore(north(KORAMANGALA, 1200)))
                .isEqualTo(Result.success(new ServingStore(store.id(), "Koramangala", 1200)));
    }

    @Test
    void findServingStoreWhenOutsideEveryRadiusShouldReturnNotServiceable() {
        add("Koramangala", KORAMANGALA, 3000, everyDay("06:00", "23:00"));

        assertThat(service.findServingStore(north(KORAMANGALA, 3100)))
                .isEqualTo(Result.failure(new ServiceabilityFailure.NotServiceable()));
        assertThat(service.findServingStore(MYSURU))
                .isEqualTo(Result.failure(new ServiceabilityFailure.NotServiceable()));
    }

    @Test
    void findServingStoreWhenTwoOpenStoresCoverShouldReturnNearest() {
        GeoPoint between = north(KORAMANGALA, 1500);
        add("Far", north(KORAMANGALA, 4000), 5000, everyDay("06:00", "23:00"));
        DarkStoreDetails near = add("Near", KORAMANGALA, 5000, everyDay("06:00", "23:00"));

        assertThat(service.findServingStore(between).fold(ServingStore::storeId, failure -> null))
                .isEqualTo(near.id());
    }

    @Test
    void findServingStoreWhenNearestClosedShouldReturnNextNearestOpen() {
        GeoPoint between = north(KORAMANGALA, 1500);
        add("Near", KORAMANGALA, 5000, everyDay("18:00", "23:00"));
        DarkStoreDetails far = add("Far", north(KORAMANGALA, 4000), 5000, everyDay("06:00", "23:00"));

        assertThat(service.findServingStore(between))
                .isEqualTo(Result.success(new ServingStore(far.id(), "Far", 2500)));
    }

    @Test
    void findServingStoreWhenAllClosedShouldNameFirstToOpen() {
        GeoPoint between = north(KORAMANGALA, 1500);
        add("Near", KORAMANGALA, 5000, everyDay("18:00", "23:00"));
        DarkStoreDetails far = add("Far", north(KORAMANGALA, 4000), 5000, everyDay("12:00", "23:00"));

        assertThat(service.findServingStore(between)).isEqualTo(Result.failure(
                new ServiceabilityFailure.StoreClosed(far.id(), "Far", ist("2026-12-02T12:00:00"))));
    }

    @Test
    void findServingStoreWhenStoreInactiveShouldNotReturnIt() {
        DarkStoreDetails store = add("Koramangala", KORAMANGALA, 3000, everyDay("06:00", "23:00"));
        jdbc.update("UPDATE storenetwork.dark_stores SET status = 'INACTIVE' WHERE id = ?", store.id().value());

        assertThat(service.findServingStore(KORAMANGALA))
                .isEqualTo(Result.failure(new ServiceabilityFailure.NotServiceable()));
    }

    @Test
    void findServingStoreWhenStoresFarApartShouldServeOwnAreasOnly() {
        DarkStoreDetails koramangala = add("Koramangala", KORAMANGALA, 3000, everyDay("06:00", "23:00"));
        DarkStoreDetails indiranagar = add("Indiranagar", INDIRANAGAR, 3000, everyDay("06:00", "23:00"));

        assertThat(service.findServingStore(KORAMANGALA).fold(ServingStore::storeId, failure -> null))
                .isEqualTo(koramangala.id());
        assertThat(service.findServingStore(INDIRANAGAR).fold(ServingStore::storeId, failure -> null))
                .isEqualTo(indiranagar.id());
    }

    private DarkStoreDetails add(String name, GeoPoint location, int radius, List<OpeningHours> hours) {
        DarkStoreDetails store = service.addDarkStore(new AddDarkStoreCommand(name, name + " Main Road", location,
                radius, KOLKATA, hours));
        entityManager.flush();
        entityManager.clear();
        return store;
    }

    private static Instant ist(String localDateTime) {
        return LocalDateTime.parse(localDateTime).atZone(KOLKATA).toInstant();
    }
}