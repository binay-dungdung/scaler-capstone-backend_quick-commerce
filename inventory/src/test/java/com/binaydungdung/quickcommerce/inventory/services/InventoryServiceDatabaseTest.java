package com.binaydungdung.quickcommerce.inventory.services;

import com.binaydungdung.quickcommerce.catalog.api.CatalogService;
import com.binaydungdung.quickcommerce.catalog.api.Paging;
import com.binaydungdung.quickcommerce.catalog.api.ProductDetails;
import com.binaydungdung.quickcommerce.catalog.api.ProductId;
import com.binaydungdung.quickcommerce.inventory.api.Availability;
import com.binaydungdung.quickcommerce.inventory.api.InStockChanged;
import com.binaydungdung.quickcommerce.inventory.api.InventoryService;
import com.binaydungdung.quickcommerce.inventory.api.MovementKind;
import com.binaydungdung.quickcommerce.inventory.api.ProductAvailability;
import com.binaydungdung.quickcommerce.inventory.api.ReceiveStockCommand;
import com.binaydungdung.quickcommerce.inventory.api.ReceiveStockFailure;
import com.binaydungdung.quickcommerce.inventory.api.ReservationDetails;
import com.binaydungdung.quickcommerce.inventory.api.ReservationFailure;
import com.binaydungdung.quickcommerce.inventory.api.ReservationId;
import com.binaydungdung.quickcommerce.inventory.api.ReservationItem;
import com.binaydungdung.quickcommerce.inventory.api.ReservationStatus;
import com.binaydungdung.quickcommerce.inventory.api.ReserveStockCommand;
import com.binaydungdung.quickcommerce.inventory.api.ReserveStockFailure;
import com.binaydungdung.quickcommerce.inventory.api.StockLevel;
import com.binaydungdung.quickcommerce.inventory.api.StockMovementDetails;
import com.binaydungdung.quickcommerce.inventory.api.StockMovementPage;
import com.binaydungdung.quickcommerce.inventory.api.WriteOffFailure;
import com.binaydungdung.quickcommerce.inventory.api.WriteOffReason;
import com.binaydungdung.quickcommerce.inventory.api.WriteOffStockCommand;
import com.binaydungdung.quickcommerce.inventory.configs.InventoryConfiguration;
import com.binaydungdung.quickcommerce.inventory.models.StockMovement;
import com.binaydungdung.quickcommerce.inventory.repositories.StockMovementRepository;
import com.binaydungdung.quickcommerce.shared.audit.AuditActor;
import com.binaydungdung.quickcommerce.shared.audit.AuditRecorded;
import com.binaydungdung.quickcommerce.shared.audit.AuditTarget;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import com.binaydungdung.quickcommerce.shared.testing.MovableClock;
import com.binaydungdung.quickcommerce.shared.testing.RecordingEventPublisher;
import com.binaydungdung.quickcommerce.shared.testing.TestPostgres;
import com.binaydungdung.quickcommerce.storenetwork.api.DarkStoreDetails;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreNetworkService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static com.binaydungdung.quickcommerce.inventory.TestInventory.NOW;
import static com.binaydungdung.quickcommerce.inventory.TestInventory.STAFF;
import static com.binaydungdung.quickcommerce.inventory.TestInventory.newProductId;
import static com.binaydungdung.quickcommerce.inventory.TestInventory.newStoreId;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The service bean on a real database. Each call commits on its own, as in the app, so the concurrency tests see
 * what concurrent checkouts would. Stores and products are new for every test, so tests never share stock.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({DefaultInventoryService.class, InventoryConfiguration.class})
class InventoryServiceDatabaseTest {

    private static final Duration HOLD = Duration.ofMinutes(15);

    private final StoreId store = newStoreId();
    private final ProductId milk = newProductId();
    private final ProductId bread = newProductId();
    private final ProductId eggs = newProductId();

    @MockitoBean
    private StoreNetworkService stores;
    @MockitoBean
    private CatalogService catalog;
    @Autowired
    private InventoryService inventory;
    @Autowired
    private ReservationExpiry expiry;
    @Autowired
    private StockMovementRepository movements;
    @Autowired
    private MovableClock clock;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private RecordingEventPublisher events;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        TestPostgres.register(registry, "inventory");
    }

    @BeforeEach
    void setUp() {
        clock.moveTo(NOW);
        jdbc.update("UPDATE inventory.reservations SET status = 'RELEASED', ended_at = created_at "
                + "WHERE status = 'ACTIVE'");
        when(stores.findDarkStore(any())).thenReturn(Optional.of(mock(DarkStoreDetails.class)));
        when(catalog.findProduct(any())).thenReturn(Optional.of(mock(ProductDetails.class)));
    }

    @Test
    void receiveStockShouldAddUnitsAndRecordMovement() {
        receive(milk, 10);
        StockLevel level = success(inventory.receiveStock(new ReceiveStockCommand(store, milk, 5, STAFF)));

        assertThat(level).isEqualTo(new StockLevel(store, milk, 15, 0, 15));
        assertThat(movementsOf(milk))
                .extracting(StockMovement::getKind, StockMovement::getQuantity, StockMovement::getRecordedBy)
                .containsExactlyInAnyOrder(tuple(MovementKind.RECEIVED, 10, STAFF.value()),
                        tuple(MovementKind.RECEIVED, 5, STAFF.value()));
    }

    @Test
    void receiveStockAndWriteOffStockShouldWriteToAuditLog() {
        receive(milk, 10);
        success(inventory.writeOffStock(new WriteOffStockCommand(store, milk, 2, WriteOffReason.EXPIRED, STAFF)));
        failure(inventory.writeOffStock(new WriteOffStockCommand(store, milk, 50, WriteOffReason.EXPIRED, STAFF)));

        List<AuditRecorded> audited = events.published(AuditRecorded.class).stream()
                .filter(record -> record.target().equals(AuditTarget.of("store", store.value())))
                .filter(record -> milk.value().toString().equals(record.details().get("productId")))
                .toList();
        assertThat(audited).extracting(AuditRecorded::action, AuditRecorded::actor, AuditRecorded::details)
                .containsExactly(
                        tuple("stock.received", AuditActor.account(STAFF.value()),
                                Map.of("productId", milk.value().toString(), "quantity", "10")),
                        tuple("stock.written-off", AuditActor.account(STAFF.value()),
                                Map.of("productId", milk.value().toString(), "quantity", "2", "reason", "EXPIRED")));
    }

    @Test
    void receiveStockWhenStoreHadNoneShouldPublishInStockOnce() {
        receive(milk, 10);
        receive(milk, 5);

        assertThat(stockEvents(milk)).extracting(InStockChanged::storeId, InStockChanged::inStock,
                        InStockChanged::version, InStockChanged::occurredAt)
                .containsExactly(tuple(store.value(), true, 0L, NOW));
        assertThat(stockEvents(milk).get(0).key()).isEqualTo(milk.value().toString());
    }

    @Test
    void reserveStockWhenLastUnitsAreHeldShouldPublishOutOfStockThenInStockOnRelease() {
        receive(milk, 3);
        ReservationDetails first = reserve(new ReservationItem(milk, 1));
        ReservationDetails second = reserve(new ReservationItem(milk, 2));

        success(inventory.releaseReservation(first.id()));
        success(inventory.releaseReservation(second.id()));

        assertThat(stockEvents(milk)).extracting(InStockChanged::inStock, InStockChanged::version)
                .containsExactly(tuple(true, 0L), tuple(false, 2L), tuple(true, 3L));
    }

    @Test
    void writeOffStockWhenLastUnitsGoShouldPublishOutOfStock() {
        receive(milk, 2);
        success(inventory.writeOffStock(new WriteOffStockCommand(store, milk, 1, WriteOffReason.DAMAGED, STAFF)));
        success(inventory.writeOffStock(new WriteOffStockCommand(store, milk, 1, WriteOffReason.DAMAGED, STAFF)));

        assertThat(stockEvents(milk)).extracting(InStockChanged::inStock, InStockChanged::version)
                .containsExactly(tuple(true, 0L), tuple(false, 2L));
    }

    @Test
    void markPickedShouldPublishNothing() {
        receive(milk, 2);
        ReservationDetails reservation = reserve(new ReservationItem(milk, 2));

        success(inventory.markPicked(reservation.id()));

        assertThat(stockEvents(milk)).extracting(InStockChanged::inStock).containsExactly(true, false);
        assertThat(inventory.currentStockOf(List.of(milk))).singleElement()
                .satisfies(row -> assertThat(row.version()).isEqualTo(2L));
    }

    @Test
    void expireRunOutWhenUnitsComeBackShouldPublishInStock() {
        receive(milk, 1);
        reserve(new ReservationItem(milk, 1));
        clock.moveBy(HOLD);

        assertThat(expiry.expireRunOut()).isEqualTo(1);

        assertThat(stockEvents(milk)).extracting(InStockChanged::inStock).containsExactly(true, false, true);
    }

    @Test
    void currentStockOfShouldDescribeEveryStoreByProductThenStore() {
        StoreId otherStore = newStoreId();
        receive(milk, 2);
        receive(bread, 1);
        success(inventory.receiveStock(new ReceiveStockCommand(otherStore, milk, 1, STAFF)));
        success(inventory.reserveStock(new ReserveStockCommand(otherStore, List.of(new ReservationItem(milk, 1)),
                HOLD)));

        List<InStockChanged> current = inventory.currentStockOf(List.of(milk, bread, eggs, milk));

        List<InStockChanged> expected = new ArrayList<>(List.of(
                InStockChanged.of(store.value(), milk.value(), true, 0, NOW),
                InStockChanged.of(otherStore.value(), milk.value(), false, 1, NOW),
                InStockChanged.of(store.value(), bread.value(), true, 0, NOW)));
        // Postgres orders UUIDs byte by byte, like their text; UUID.compareTo compares signed numbers instead.
        expected.sort(Comparator.comparing((InStockChanged row) -> row.productId().toString())
                .thenComparing(row -> row.storeId().toString()));
        assertThat(current).extracting(InStockChanged::productId, InStockChanged::storeId, InStockChanged::inStock,
                        InStockChanged::version)
                .containsExactlyElementsOf(expected.stream().map(row -> tuple(row.productId(), row.storeId(),
                        row.inStock(), row.version())).toList());
        assertThat(inventory.currentStockOf(List.of())).isEmpty();
    }

    @Test
    void receiveStockWhenStoreUnknownOrProductInactiveShouldRefuse() {
        when(stores.findDarkStore(store)).thenReturn(Optional.empty());
        assertThat(failure(inventory.receiveStock(new ReceiveStockCommand(store, milk, 5, STAFF))))
                .isEqualTo(new ReceiveStockFailure.UnknownStore(store));

        when(stores.findDarkStore(store)).thenReturn(Optional.of(mock(DarkStoreDetails.class)));
        when(catalog.findProduct(milk)).thenReturn(Optional.empty());
        assertThat(failure(inventory.receiveStock(new ReceiveStockCommand(store, milk, 5, STAFF))))
                .isEqualTo(new ReceiveStockFailure.UnknownProduct(milk));

        assertThat(inventory.findStockLevel(store, milk)).isEmpty();
        assertThat(movementsOf(milk)).isEmpty();
    }

    @Test
    void writeOffStockWhenUnitsAreHeldShouldWriteOffOnlyAvailable() {
        receive(milk, 5);
        reserve(new ReservationItem(milk, 3));

        assertThat(failure(inventory.writeOffStock(
                new WriteOffStockCommand(store, milk, 3, WriteOffReason.DAMAGED, STAFF))))
                .isEqualTo(new WriteOffFailure.NotEnoughStock(2));
        StockLevel level = success(inventory.writeOffStock(
                new WriteOffStockCommand(store, milk, 2, WriteOffReason.DAMAGED, STAFF)));

        assertThat(level).isEqualTo(new StockLevel(store, milk, 3, 3, 0));
        assertThat(movementsOf(milk)).filteredOn(movement -> movement.getKind() == MovementKind.WRITTEN_OFF)
                .extracting(StockMovement::getQuantity, StockMovement::getWriteOffReason, StockMovement::getRecordedBy)
                .containsExactly(tuple(2, WriteOffReason.DAMAGED, STAFF.value()));
    }

    @Test
    void listMovementsShouldReturnNewestFirstPageByPage() {
        receive(milk, 10);
        clock.moveBy(Duration.ofMinutes(1));
        ReservationDetails held = reserve(new ReservationItem(milk, 3));
        clock.moveBy(Duration.ofMinutes(1));
        success(inventory.writeOffStock(new WriteOffStockCommand(store, milk, 2, WriteOffReason.EXPIRED, STAFF)));

        StockMovementPage first = inventory.listMovements(store, milk, new Paging(0, 2));
        StockMovementPage second = inventory.listMovements(store, milk, new Paging(1, 2));

        assertThat(first.hasMore()).isTrue();
        assertThat(first.movements())
                .extracting(StockMovementDetails::kind, StockMovementDetails::quantity,
                        StockMovementDetails::writeOffReason, StockMovementDetails::reservationId,
                        StockMovementDetails::recordedBy, StockMovementDetails::recordedAt)
                .containsExactly(
                        tuple(MovementKind.WRITTEN_OFF, 2, WriteOffReason.EXPIRED, null, STAFF,
                                NOW.plus(Duration.ofMinutes(2))),
                        tuple(MovementKind.RESERVED, 3, null, held.id(), null, NOW.plus(Duration.ofMinutes(1))));
        assertThat(second.hasMore()).isFalse();
        assertThat(second.movements()).extracting(StockMovementDetails::kind, StockMovementDetails::recordedBy)
                .containsExactly(tuple(MovementKind.RECEIVED, STAFF));
        assertThat(inventory.listMovements(store, bread, new Paging(0, 2)).movements()).isEmpty();
    }

    @Test
    void writeOffStockWhenStoreNeverHadProductShouldFindNothingAvailable() {
        assertThat(failure(inventory.writeOffStock(
                new WriteOffStockCommand(store, milk, 1, WriteOffReason.LOST, STAFF))))
                .isEqualTo(new WriteOffFailure.NotEnoughStock(0));
    }

    @Test
    void checkAvailabilityShouldReturnBandNotCount() {
        receive(milk, 6);
        receive(bread, 5);
        receive(eggs, 1);
        reserve(new ReservationItem(eggs, 1));
        ProductId neverStocked = newProductId();

        List<ProductAvailability> answer = inventory.checkAvailability(store,
                List.of(neverStocked, milk, bread, eggs, milk));

        assertThat(answer).containsExactly(
                new ProductAvailability(neverStocked, Availability.OUT_OF_STOCK),
                new ProductAvailability(milk, Availability.IN_STOCK),
                new ProductAvailability(bread, Availability.FEW_LEFT),
                new ProductAvailability(eggs, Availability.OUT_OF_STOCK));
    }

    @Test
    void reserveStockShouldHoldEveryItemAndRecordIt() {
        receive(milk, 5);
        receive(bread, 5);

        ReservationDetails reservation = reserve(new ReservationItem(milk, 2), new ReservationItem(bread, 1));

        assertThat(reservation.status()).isEqualTo(ReservationStatus.ACTIVE);
        assertThat(reservation.storeId()).isEqualTo(store);
        assertThat(reservation.items()).containsExactly(new ReservationItem(milk, 2), new ReservationItem(bread, 1));
        assertThat(reservation.createdAt()).isEqualTo(NOW);
        assertThat(reservation.expiresAt()).isEqualTo(NOW.plus(HOLD));
        assertThat(reservation.endedAt()).isNull();
        assertThat(level(milk)).isEqualTo(new StockLevel(store, milk, 5, 2, 3));
        assertThat(level(bread)).isEqualTo(new StockLevel(store, bread, 5, 1, 4));
        assertThat(movements.findByReservationId(reservation.id().value()))
                .extracting(StockMovement::getKind).containsOnly(MovementKind.RESERVED).hasSize(2);
        assertThat(inventory.findReservation(reservation.id())).contains(reservation);
    }

    @Test
    void reserveStockWhenItemIsShortShouldHoldNothingAndListShortItems() {
        receive(milk, 5);
        receive(bread, 1);

        ReserveStockFailure failure = failure(inventory.reserveStock(new ReserveStockCommand(store,
                List.of(new ReservationItem(eggs, 1), new ReservationItem(milk, 2), new ReservationItem(bread, 3)),
                HOLD)));

        assertThat(failure).isEqualTo(new ReserveStockFailure.NotEnoughStock(List.of(
                new ReserveStockFailure.Shortage(eggs, 1, 0),
                new ReserveStockFailure.Shortage(bread, 3, 1))));
        assertThat(level(milk)).isEqualTo(new StockLevel(store, milk, 5, 0, 5));
        assertThat(level(bread)).isEqualTo(new StockLevel(store, bread, 1, 0, 1));
        assertThat(movementsOf(milk)).extracting(StockMovement::getKind).containsExactly(MovementKind.RECEIVED);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM inventory.reservations WHERE store_id = ?",
                Integer.class, store.value())).isZero();
    }

    @Test
    void markPickedShouldTakeHeldUnitsOutOfStore() {
        receive(milk, 5);
        ReservationDetails reservation = reserve(new ReservationItem(milk, 2));
        clock.moveBy(Duration.ofMinutes(10));

        ReservationDetails picked = success(inventory.markPicked(reservation.id()));

        assertThat(picked.status()).isEqualTo(ReservationStatus.PICKED);
        assertThat(picked.endedAt()).isEqualTo(NOW.plus(Duration.ofMinutes(10)));
        assertThat(level(milk)).isEqualTo(new StockLevel(store, milk, 3, 0, 3));
    }

    @Test
    void releaseReservationShouldGiveHeldUnitsBack() {
        receive(milk, 5);
        ReservationDetails reservation = reserve(new ReservationItem(milk, 2));

        ReservationDetails released = success(inventory.releaseReservation(reservation.id()));

        assertThat(released.status()).isEqualTo(ReservationStatus.RELEASED);
        assertThat(level(milk)).isEqualTo(new StockLevel(store, milk, 5, 0, 5));
    }

    @Test
    void releaseReservationWhenAlreadyEndedShouldRefuse() {
        receive(milk, 5);
        ReservationDetails reservation = reserve(new ReservationItem(milk, 2));
        success(inventory.releaseReservation(reservation.id()));

        assertThat(failure(inventory.releaseReservation(reservation.id())))
                .isEqualTo(new ReservationFailure.AlreadyEnded(reservation.id(), ReservationStatus.RELEASED));
        assertThat(failure(inventory.markPicked(reservation.id())))
                .isEqualTo(new ReservationFailure.AlreadyEnded(reservation.id(), ReservationStatus.RELEASED));
        assertThat(level(milk)).isEqualTo(new StockLevel(store, milk, 5, 0, 5));
    }

    @Test
    void markPickedWhenReservationIsUnknownShouldReturnNotFound() {
        ReservationId unknown = new ReservationId(UUID.randomUUID());

        assertThat(failure(inventory.markPicked(unknown))).isEqualTo(new ReservationFailure.NotFound(unknown));
        assertThat(failure(inventory.releaseReservation(unknown))).isEqualTo(new ReservationFailure.NotFound(unknown));
        assertThat(inventory.findReservation(unknown)).isEmpty();
    }

    @Test
    void markPickedWhenHoldRanOutShouldRefuseButAllowRelease() {
        receive(milk, 5);
        ReservationDetails reservation = reserve(new ReservationItem(milk, 2));
        clock.moveBy(HOLD);

        assertThat(failure(inventory.markPicked(reservation.id())))
                .isEqualTo(new ReservationFailure.HoldRanOut(reservation.id()));
        assertThat(level(milk).reserved()).isEqualTo(2);

        assertThat(success(inventory.releaseReservation(reservation.id())).status())
                .isEqualTo(ReservationStatus.RELEASED);
        assertThat(level(milk).reserved()).isZero();
    }

    @Test
    void holdUntilPickedShouldKeepUnitsHeldPastHold() {
        receive(milk, 5);
        ReservationDetails reservation = reserve(new ReservationItem(milk, 2));
        clock.moveBy(Duration.ofMinutes(5));

        ReservationDetails held = success(inventory.holdUntilPicked(reservation.id()));
        clock.moveBy(Duration.ofHours(2));

        assertThat(held.status()).isEqualTo(ReservationStatus.ACTIVE);
        assertThat(held.expiresAt()).isNull();
        assertThat(success(inventory.holdUntilPicked(reservation.id())).expiresAt()).isNull();
        assertThat(expiry.expireRunOut()).isZero();
        assertThat(level(milk)).isEqualTo(new StockLevel(store, milk, 5, 2, 3));
        assertThat(success(inventory.markPicked(reservation.id())).status()).isEqualTo(ReservationStatus.PICKED);
        assertThat(level(milk)).isEqualTo(new StockLevel(store, milk, 3, 0, 3));
    }

    @Test
    void releaseReservationWhenHeldUntilPickedShouldRelease() {
        receive(milk, 5);
        ReservationDetails reservation = reserve(new ReservationItem(milk, 2));
        success(inventory.holdUntilPicked(reservation.id()));

        assertThat(success(inventory.releaseReservation(reservation.id())).status())
                .isEqualTo(ReservationStatus.RELEASED);
        assertThat(level(milk)).isEqualTo(new StockLevel(store, milk, 5, 0, 5));
    }

    @Test
    void holdUntilPickedWhenHoldRanOutOrEndedShouldRefuse() {
        receive(milk, 5);
        ReservationDetails runOut = reserve(new ReservationItem(milk, 1));
        ReservationDetails released = reserve(new ReservationItem(milk, 1));
        success(inventory.releaseReservation(released.id()));
        clock.moveBy(HOLD);
        ReservationId unknown = new ReservationId(UUID.randomUUID());

        assertThat(failure(inventory.holdUntilPicked(runOut.id())))
                .isEqualTo(new ReservationFailure.HoldRanOut(runOut.id()));
        assertThat(failure(inventory.holdUntilPicked(released.id())))
                .isEqualTo(new ReservationFailure.AlreadyEnded(released.id(), ReservationStatus.RELEASED));
        assertThat(failure(inventory.holdUntilPicked(unknown))).isEqualTo(new ReservationFailure.NotFound(unknown));
        assertThat(expiry.expireRunOut()).isEqualTo(1);
    }

    @Test
    void expireRunOutShouldGiveBackUnitsWhoseHoldRanOut() {
        receive(milk, 5);
        receive(bread, 5);
        ReservationDetails runOut = reserve(new ReservationItem(milk, 2), new ReservationItem(bread, 1));
        ReservationDetails alsoRunOut = reserve(new ReservationItem(milk, 1));
        clock.moveBy(Duration.ofMinutes(5));
        ReservationDetails stillHeld = reserve(new ReservationItem(milk, 1));
        clock.moveBy(Duration.ofMinutes(10));

        assertThat(expiry.expireRunOut()).isEqualTo(2);

        assertThat(inventory.findReservation(runOut.id()).orElseThrow().status()).isEqualTo(ReservationStatus.EXPIRED);
        assertThat(inventory.findReservation(alsoRunOut.id()).orElseThrow().status())
                .isEqualTo(ReservationStatus.EXPIRED);
        assertThat(inventory.findReservation(stillHeld.id()).orElseThrow().status())
                .isEqualTo(ReservationStatus.ACTIVE);
        assertThat(level(milk)).isEqualTo(new StockLevel(store, milk, 5, 1, 4));
        assertThat(level(bread)).isEqualTo(new StockLevel(store, bread, 5, 0, 5));
        assertThat(movements.findByReservationId(runOut.id().value())).extracting(StockMovement::getKind)
                .containsExactlyInAnyOrder(MovementKind.RESERVED, MovementKind.RESERVED, MovementKind.EXPIRED,
                        MovementKind.EXPIRED);
        assertThat(expiry.expireRunOut()).isZero();
    }

    @Test
    void listMovementsShouldAddUpToStockCounts() {
        receive(milk, 20);
        success(inventory.writeOffStock(new WriteOffStockCommand(store, milk, 2, WriteOffReason.EXPIRED, STAFF)));
        ReservationDetails picked = reserve(new ReservationItem(milk, 3));
        ReservationDetails released = reserve(new ReservationItem(milk, 4));
        reserve(new ReservationItem(milk, 5));
        clock.moveBy(Duration.ofMinutes(1));
        ReservationDetails expired = reserve(new ReservationItem(milk, 1));
        success(inventory.markPicked(picked.id()));
        success(inventory.releaseReservation(released.id()));
        clock.moveTo(expired.expiresAt());
        assertThat(expiry.expireRunOut()).isEqualTo(2);

        int onHand = 0;
        int reserved = 0;
        for (StockMovement movement : movementsOf(milk)) {
            int quantity = movement.getQuantity();
            switch (movement.getKind()) {
                case RECEIVED -> onHand += quantity;
                case WRITTEN_OFF -> onHand -= quantity;
                case RESERVED -> reserved += quantity;
                case PICKED -> {
                    onHand -= quantity;
                    reserved -= quantity;
                }
                case RELEASED, EXPIRED -> reserved -= quantity;
            }
        }
        StockLevel level = level(milk);
        assertThat(onHand).isEqualTo(level.onHand()).isEqualTo(15);
        assertThat(reserved).isEqualTo(level.reserved()).isZero();
    }

    @Test
    void reserveStockWhenManyAtOnceShouldNeverSellMoreThanStoreHas() throws Exception {
        receive(milk, 10);

        List<Result<ReservationDetails, ReserveStockFailure>> results = runAtOnce(30, () ->
                inventory.reserveStock(new ReserveStockCommand(store, List.of(new ReservationItem(milk, 1)), HOLD)));

        assertThat(results.stream().filter(Result::isSuccess).count()).isEqualTo(10);
        assertThat(level(milk)).isEqualTo(new StockLevel(store, milk, 10, 10, 0));
    }

    @Test
    void reserveStockWhenSameItemsInAnyOrderShouldNotDeadlock() throws Exception {
        receive(milk, 1000);
        receive(bread, 1000);
        List<ReservationItem> milkFirst = List.of(new ReservationItem(milk, 1), new ReservationItem(bread, 1));
        List<ReservationItem> breadFirst = List.of(new ReservationItem(bread, 1), new ReservationItem(milk, 1));
        int[] next = {0};

        List<Result<ReservationDetails, ReserveStockFailure>> results = runAtOnce(40, () -> {
            List<ReservationItem> items;
            synchronized (next) {
                items = next[0]++ % 2 == 0 ? milkFirst : breadFirst;
            }
            return inventory.reserveStock(new ReserveStockCommand(store, items, HOLD));
        });

        assertThat(results).allMatch(Result::isSuccess);
        assertThat(level(milk).reserved()).isEqualTo(40);
        assertThat(level(bread).reserved()).isEqualTo(40);
    }

    @Test
    void releaseReservationWhenRacingExpiryShouldGiveUnitsBackOnce() throws Exception {
        receive(milk, 50);
        List<ReservationId> ids = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            ids.add(reserve(new ReservationItem(milk, 1)).id());
        }
        clock.moveBy(HOLD);
        int[] next = {0};

        runAtOnce(21, (Callable<Object>) () -> {
            int index;
            synchronized (next) {
                index = next[0]++;
            }
            if (index == 0) {
                return expiry.expireRunOut();
            }
            return inventory.releaseReservation(ids.get(index - 1));
        });

        assertThat(level(milk)).isEqualTo(new StockLevel(store, milk, 50, 0, 50));
        assertThat(ids).allSatisfy(id -> assertThat(inventory.findReservation(id).orElseThrow().status())
                .isIn(ReservationStatus.RELEASED, ReservationStatus.EXPIRED));
        assertThat(movementsOf(milk).stream()
                .filter(movement -> movement.getKind() == MovementKind.RELEASED
                        || movement.getKind() == MovementKind.EXPIRED)).hasSize(20);
    }

    private void receive(ProductId product, int quantity) {
        success(inventory.receiveStock(new ReceiveStockCommand(store, product, quantity, STAFF)));
    }

    private ReservationDetails reserve(ReservationItem... items) {
        return success(inventory.reserveStock(new ReserveStockCommand(store, List.of(items), HOLD)));
    }

    private List<InStockChanged> stockEvents(ProductId product) {
        return events.published(InStockChanged.class).stream()
                .filter(event -> event.productId().equals(product.value()))
                .toList();
    }

    private StockLevel level(ProductId product) {
        return inventory.findStockLevel(store, product).orElseThrow();
    }

    private List<StockMovement> movementsOf(ProductId product) {
        return movements.findByStoreIdAndProductIdOrderByCreatedAt(store.value(), product.value());
    }

    /** Starts every task at the same moment on its own thread and waits for all of them. */
    private static <T> List<T> runAtOnce(int tasks, Callable<T> task) throws Exception {
        ExecutorService threads = Executors.newFixedThreadPool(tasks);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<T>> futures = new ArrayList<>();
            for (int i = 0; i < tasks; i++) {
                futures.add(threads.submit(() -> {
                    start.await();
                    return task.call();
                }));
            }
            start.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) {
                results.add(future.get(30, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            threads.shutdownNow();
        }
    }

    private static <S, F> S success(Result<S, F> result) {
        return result.fold(value -> value, reason -> {
            throw new AssertionError("Expected success but got " + reason);
        });
    }

    private static <S, F> F failure(Result<S, F> result) {
        return result.fold(value -> {
            throw new AssertionError("Expected failure but got " + value);
        }, reason -> reason);
    }
}