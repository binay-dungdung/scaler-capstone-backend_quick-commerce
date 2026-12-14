package com.binaydungdung.quickcommerce.storenetwork.services;

import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.identity.api.account.AccountService;
import com.binaydungdung.quickcommerce.identity.api.account.Role;
import com.binaydungdung.quickcommerce.shared.audit.AuditActor;
import com.binaydungdung.quickcommerce.shared.audit.AuditRecorded;
import com.binaydungdung.quickcommerce.shared.audit.AuditTarget;
import com.binaydungdung.quickcommerce.shared.domain.events.DomainEventPublisher;
import com.binaydungdung.quickcommerce.shared.domain.geo.GeoPoint;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import com.binaydungdung.quickcommerce.shared.testing.TestPostgres;
import com.binaydungdung.quickcommerce.storenetwork.api.AddDarkStoreCommand;
import com.binaydungdung.quickcommerce.storenetwork.api.AssignOperatorFailure;
import com.binaydungdung.quickcommerce.storenetwork.api.DarkStoreDetails;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreOperatorDetails;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreStaff;
import com.binaydungdung.quickcommerce.storenetwork.repositories.DarkStoreRepository;
import com.binaydungdung.quickcommerce.storenetwork.repositories.StoreOperatorRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.binaydungdung.quickcommerce.storenetwork.TestStores.INDIRANAGAR;
import static com.binaydungdung.quickcommerce.storenetwork.TestStores.KOLKATA;
import static com.binaydungdung.quickcommerce.storenetwork.TestStores.KORAMANGALA;
import static com.binaydungdung.quickcommerce.storenetwork.TestStores.everyDay;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The service and the role listener on a real database, with the identity module's account service mocked. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class StoreOperatorServiceDatabaseTest {

    private static final Instant NOW = Instant.parse("2026-12-09T04:30:00Z");
    private static final AccountId ADMIN = new AccountId(UUID.fromString("4c2f8d61-0b6e-4a8e-9a57-2f0d3c8b1e01"));

    @Autowired
    private DarkStoreRepository darkStores;
    @Autowired
    private StoreOperatorRepository operators;
    @Autowired
    private EntityManager entityManager;
    @MockitoBean
    private AccountService accountService;

    private final DomainEventPublisher events = mock(DomainEventPublisher.class);
    private DefaultStoreOperatorService service;
    private StoreOperatorRoleListener roleListener;
    private final AccountId binay = AccountId.newId();
    private StoreId koramangala;
    private StoreId indiranagar;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        TestPostgres.register(registry, "storenetwork");
    }

    @BeforeEach
    void setUp() {
        Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
        DefaultStoreNetworkService stores = new DefaultStoreNetworkService(darkStores, events, clock);
        service = new DefaultStoreOperatorService(operators, darkStores,
                new DefaultStoreAccessService(operators), accountService, events, clock);
        roleListener = new StoreOperatorRoleListener(operators);
        koramangala = add(stores, "Koramangala", KORAMANGALA).id();
        indiranagar = add(stores, "Indiranagar", INDIRANAGAR).id();
        when(accountService.holdsRole(binay, Role.STORE_OPERATOR)).thenReturn(true);
        clearInvocations(events);
    }

    @Test
    void assignOperatorShouldRunOnlyThatStore() {
        StoreOperatorDetails assigned = success(service.assignOperator(koramangala, binay, ADMIN));

        assertThat(assigned).isEqualTo(new StoreOperatorDetails(koramangala, binay, ADMIN, NOW));
        assertThat(service.runsStore(new StoreStaff(binay, false), koramangala)).isTrue();
        assertThat(service.runsStore(new StoreStaff(binay, false), indiranagar)).isFalse();
        assertThat(service.listOperators(koramangala)).containsExactly(assigned);
        assertThat(service.listStoresRunBy(binay)).extracting(DarkStoreDetails::id).containsExactly(koramangala);
    }

    @Test
    void assignOperatorAndRemoveOperatorShouldWriteToAuditLogOnce() {
        success(service.assignOperator(koramangala, binay, ADMIN));
        success(service.assignOperator(koramangala, binay, ADMIN));
        service.removeOperator(koramangala, binay);
        service.removeOperator(koramangala, binay);

        ArgumentCaptor<AuditRecorded> records = ArgumentCaptor.forClass(AuditRecorded.class);
        verify(events, atLeastOnce()).publish(records.capture());
        List<AuditRecorded> audited = records.getAllValues();
        assertThat(audited).extracting(AuditRecorded::action)
                .containsExactly("store.operator-added", "store.operator-removed");
        assertThat(audited.get(0).actor()).isEqualTo(AuditActor.account(ADMIN.value()));
        assertThat(audited).extracting(AuditRecorded::target)
                .containsOnly(AuditTarget.of("store", koramangala.value()));
        assertThat(audited).extracting(AuditRecorded::details)
                .containsOnly(Map.of("accountId", binay.value().toString()));
    }

    @Test
    void runsStoreWhenPlatformAdminShouldReturnTrueForEveryStore() {
        assertThat(service.runsStore(new StoreStaff(ADMIN, true), koramangala)).isTrue();
        assertThat(service.runsStore(new StoreStaff(ADMIN, true), new StoreId(UUID.randomUUID()))).isTrue();
        assertThat(service.listStoresRunBy(ADMIN)).isEmpty();
    }

    @Test
    void assignOperatorWhenTwiceShouldKeepFirstAssignment() {
        StoreOperatorDetails first = success(service.assignOperator(koramangala, binay, ADMIN));
        AccountId otherAdmin = AccountId.newId();

        StoreOperatorDetails second = success(service.assignOperator(koramangala, binay, otherAdmin));

        assertThat(second).isEqualTo(first);
        assertThat(service.listOperators(koramangala)).hasSize(1);
    }

    @Test
    void assignOperatorWhenNotStoreOperatorOrUnknownStoreShouldRefuse() {
        AccountId customer = AccountId.newId();
        when(accountService.holdsRole(any(), any())).thenReturn(false);
        when(accountService.holdsRole(binay, Role.STORE_OPERATOR)).thenReturn(true);
        StoreId unknown = new StoreId(UUID.randomUUID());

        assertThat(service.assignOperator(koramangala, customer, ADMIN))
                .isEqualTo(Result.failure(new AssignOperatorFailure.NotAStoreOperator(customer)));
        assertThat(service.assignOperator(unknown, binay, ADMIN))
                .isEqualTo(Result.failure(new AssignOperatorFailure.StoreNotFound(unknown)));
        assertThat(service.listOperators(koramangala)).isEmpty();
    }

    @Test
    void removeOperatorShouldStopRunningStore() {
        success(service.assignOperator(koramangala, binay, ADMIN));
        success(service.assignOperator(indiranagar, binay, ADMIN));

        assertThat(service.removeOperator(koramangala, binay)).isTrue();
        assertThat(service.removeOperator(koramangala, binay)).isFalse();

        assertThat(service.runsStore(new StoreStaff(binay, false), koramangala)).isFalse();
        assertThat(service.runsStore(new StoreStaff(binay, false), indiranagar)).isTrue();
    }

    @Test
    void roleRevokedWhenStoreOperatorShouldRemoveEveryStore() {
        success(service.assignOperator(koramangala, binay, ADMIN));
        success(service.assignOperator(indiranagar, binay, ADMIN));
        AccountId otherOperator = AccountId.newId();
        when(accountService.holdsRole(otherOperator, Role.STORE_OPERATOR)).thenReturn(true);
        success(service.assignOperator(koramangala, otherOperator, ADMIN));

        roleListener.roleRevoked(binay, Role.RIDER);
        assertThat(service.listStoresRunBy(binay)).hasSize(2);

        roleListener.roleRevoked(binay, Role.STORE_OPERATOR);
        assertThat(service.listStoresRunBy(binay)).isEmpty();
        assertThat(service.listOperators(koramangala)).extracting(StoreOperatorDetails::accountId)
                .containsExactly(otherOperator);
    }

    private DarkStoreDetails add(DefaultStoreNetworkService stores, String name,
                                 GeoPoint location) {
        DarkStoreDetails store = stores.addDarkStore(new AddDarkStoreCommand(name, name + " Main Road", location,
                3000, KOLKATA, everyDay("06:00", "02:00")));
        entityManager.flush();
        return store;
    }

    private static <S, F> S success(Result<S, F> result) {
        return result.fold(value -> value, failure -> {
            throw new AssertionError("Expected success but got " + failure);
        });
    }
}
