package com.binaydungdung.quickcommerce.delivery.service;

import com.binaydungdung.quickcommerce.delivery.MovableClock;
import com.binaydungdung.quickcommerce.delivery.TestDelivery;
import com.binaydungdung.quickcommerce.delivery.TestPostgres;
import com.binaydungdung.quickcommerce.delivery.api.AddRiderFailure;
import com.binaydungdung.quickcommerce.delivery.api.RiderDetails;
import com.binaydungdung.quickcommerce.delivery.api.RiderStatus;
import com.binaydungdung.quickcommerce.delivery.repository.RiderRepository;
import com.binaydungdung.quickcommerce.identity.api.AccountId;
import com.binaydungdung.quickcommerce.identity.api.AccountService;
import com.binaydungdung.quickcommerce.identity.api.Role;
import com.binaydungdung.quickcommerce.shareddomain.geo.GeoPoint;
import com.binaydungdung.quickcommerce.shareddomain.outcome.Result;
import com.binaydungdung.quickcommerce.storenetwork.api.DarkStoreDetails;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreNetworkService;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Duration;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/** The service and the role listener on a real database, with the identity and store modules' services mocked. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class RiderServiceDatabaseTest {

    private static final AccountId OPERATOR = new AccountId(UUID.fromString("4c2f8d61-0b6e-4a8e-9a57-2f0d3c8b1e01"));

    @Autowired
    private RiderRepository riders;
    @Autowired
    private MovableClock clock;
    @MockitoBean
    private StoreNetworkService stores;
    @MockitoBean
    private AccountService accountService;

    private DefaultRiderService service;
    private RiderRoleListener roleListener;
    private final AccountId binay = AccountId.newId();
    private final StoreId koramangala = new StoreId(UUID.randomUUID());
    private final StoreId indiranagar = new StoreId(UUID.randomUUID());

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        TestPostgres.register(registry);
    }

    @BeforeEach
    void setUp() {
        clock.moveTo(TestDelivery.NOW);
        service = new DefaultRiderService(riders, stores, accountService, clock);
        roleListener = new RiderRoleListener(riders);
        when(stores.findDarkStore(any())).thenReturn(Optional.empty());
        when(stores.findDarkStore(koramangala)).thenReturn(Optional.of(store(koramangala)));
        when(stores.findDarkStore(indiranagar)).thenReturn(Optional.of(store(indiranagar)));
        when(accountService.holdsRole(binay, Role.RIDER)).thenReturn(true);
    }

    @Test
    void anAddedRiderIsOffDutyAtTheStore() {
        RiderDetails added = success(service.addRider(koramangala, binay, OPERATOR));

        assertThat(added).isEqualTo(new RiderDetails(binay, koramangala, RiderStatus.OFF_DUTY, TestDelivery.NOW,
                OPERATOR, TestDelivery.NOW));
        assertThat(service.findRider(binay)).contains(added);
        assertThat(service.listRiders(koramangala)).containsExactly(added);
        assertThat(service.listRiders(indiranagar)).isEmpty();
    }

    @Test
    void addingTwiceKeepsTheRiderAsTheyAre() {
        RiderDetails first = success(service.addRider(koramangala, binay, OPERATOR));
        service.startShift(binay);
        clock.moveBy(Duration.ofMinutes(5));

        RiderDetails second = success(service.addRider(koramangala, binay, AccountId.newId()));

        assertThat(second.addedBy()).isEqualTo(first.addedBy());
        assertThat(second.status()).isEqualTo(RiderStatus.AVAILABLE);
        assertThat(service.listRiders(koramangala)).hasSize(1);
    }

    @Test
    void aRiderIsAtOneStoreAtATime() {
        success(service.addRider(koramangala, binay, OPERATOR));

        assertThat(failure(service.addRider(indiranagar, binay, OPERATOR)))
                .isEqualTo(new AddRiderFailure.AtAnotherStore(binay, koramangala));
        assertThat(service.removeRider(indiranagar, binay)).isFalse();
        assertThat(service.removeRider(koramangala, binay)).isTrue();
        assertThat(service.removeRider(koramangala, binay)).isFalse();
        assertThat(success(service.addRider(indiranagar, binay, OPERATOR)).storeId()).isEqualTo(indiranagar);
    }

    @Test
    void onlyAnAccountWithTheRiderRoleCanBeAddedAndOnlyToAStoreThatExists() {
        AccountId customer = AccountId.newId();
        StoreId unknown = new StoreId(UUID.randomUUID());

        assertThat(failure(service.addRider(koramangala, customer, OPERATOR)))
                .isEqualTo(new AddRiderFailure.NotARider(customer));
        assertThat(failure(service.addRider(unknown, binay, OPERATOR)))
                .isEqualTo(new AddRiderFailure.StoreNotFound(unknown));
        assertThat(service.findRider(customer)).isEmpty();
        assertThat(service.findRider(binay)).isEmpty();
    }

    @Test
    void startingAndEndingAShiftChangesTheStatusOnce() {
        success(service.addRider(koramangala, binay, OPERATOR));
        clock.moveBy(Duration.ofMinutes(10));

        RiderDetails started = service.startShift(binay).orElseThrow();
        clock.moveBy(Duration.ofMinutes(1));
        RiderDetails startedAgain = service.startShift(binay).orElseThrow();

        assertThat(started.status()).isEqualTo(RiderStatus.AVAILABLE);
        assertThat(started.statusChangedAt()).isEqualTo(TestDelivery.NOW.plus(Duration.ofMinutes(10)));
        assertThat(startedAgain).isEqualTo(started);

        clock.moveBy(Duration.ofHours(8));
        RiderDetails ended = service.endShift(binay).orElseThrow();

        assertThat(ended.status()).isEqualTo(RiderStatus.OFF_DUTY);
        assertThat(ended.statusChangedAt()).isEqualTo(clock.instant());
    }

    @Test
    void anAccountThatIsNotARiderHasNoShift() {
        assertThat(service.startShift(binay)).isEmpty();
        assertThat(service.endShift(binay)).isEmpty();
    }

    @Test
    void losingTheRiderRoleTakesTheRiderOutOfTheStore() {
        success(service.addRider(koramangala, binay, OPERATOR));

        roleListener.roleRevoked(binay, Role.STORE_OPERATOR);
        assertThat(service.findRider(binay)).isPresent();

        roleListener.roleRevoked(binay, Role.RIDER);
        assertThat(service.findRider(binay)).isEmpty();
        assertThat(service.listRiders(koramangala)).isEmpty();
    }

    @Test
    void aStoresRidersComeEarliestAddedFirst() {
        AccountId second = AccountId.newId();
        when(accountService.holdsRole(second, Role.RIDER)).thenReturn(true);
        RiderDetails first = success(service.addRider(koramangala, binay, OPERATOR));
        clock.moveBy(Duration.ofSeconds(1));
        RiderDetails later = success(service.addRider(koramangala, second, OPERATOR));

        assertThat(service.listRiders(koramangala)).isEqualTo(List.of(first, later));
    }

    private static DarkStoreDetails store(StoreId id) {
        return new DarkStoreDetails(id, "Koramangala", "80 Feet Road", new GeoPoint(12.9352, 77.6245), 3000,
                ZoneId.of("Asia/Kolkata"), StoreStatus.ACTIVE, List.of(), TestDelivery.NOW);
    }

    private static <S, F> F failure(Result<S, F> result) {
        return result.fold(success -> {
            throw new AssertionError("Expected failure but got " + success);
        }, failure -> failure);
    }

    private static <S, F> S success(Result<S, F> result) {
        return result.fold(success -> success, failure -> {
            throw new AssertionError("Expected success but got " + failure);
        });
    }
}
