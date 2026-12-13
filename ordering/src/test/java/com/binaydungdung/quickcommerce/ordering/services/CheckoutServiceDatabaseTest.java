package com.binaydungdung.quickcommerce.ordering.services;

import com.binaydungdung.quickcommerce.cart.api.CartDetails;
import com.binaydungdung.quickcommerce.cart.api.CartItemDetails;
import com.binaydungdung.quickcommerce.cart.api.CartService;
import com.binaydungdung.quickcommerce.cart.api.ItemAvailability;
import com.binaydungdung.quickcommerce.catalog.api.ProductId;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.inventory.api.InventoryService;
import com.binaydungdung.quickcommerce.inventory.api.ReservationDetails;
import com.binaydungdung.quickcommerce.inventory.api.ReservationId;
import com.binaydungdung.quickcommerce.inventory.api.ReservationItem;
import com.binaydungdung.quickcommerce.inventory.api.ReservationStatus;
import com.binaydungdung.quickcommerce.inventory.api.ReserveStockCommand;
import com.binaydungdung.quickcommerce.inventory.api.ReserveStockFailure;
import com.binaydungdung.quickcommerce.ordering.api.CheckoutDetails;
import com.binaydungdung.quickcommerce.ordering.api.CheckoutFailure;
import com.binaydungdung.quickcommerce.ordering.api.CheckoutItemDetails;
import com.binaydungdung.quickcommerce.ordering.api.CheckoutService;
import com.binaydungdung.quickcommerce.ordering.api.StartCheckoutCommand;
import com.binaydungdung.quickcommerce.ordering.configs.OrderingConfiguration;
import com.binaydungdung.quickcommerce.shared.domain.money.Money;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import com.binaydungdung.quickcommerce.shared.testing.MovableClock;
import com.binaydungdung.quickcommerce.shared.testing.TestPostgres;
import com.binaydungdung.quickcommerce.storenetwork.api.ServiceabilityFailure;
import com.binaydungdung.quickcommerce.storenetwork.api.ServingStore;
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
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static com.binaydungdung.quickcommerce.ordering.TestOrdering.HOME;
import static com.binaydungdung.quickcommerce.ordering.TestOrdering.NOW;
import static com.binaydungdung.quickcommerce.ordering.TestOrdering.cartItem;
import static com.binaydungdung.quickcommerce.ordering.TestOrdering.newAccountId;
import static com.binaydungdung.quickcommerce.ordering.TestOrdering.newStoreId;
import static com.binaydungdung.quickcommerce.ordering.TestOrdering.rupees;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The service bean on a real database, with the store, cart and inventory modules replaced by mocks. The inventory
 * mock holds every item unless a test names products it has too few of. Each call commits on its own, as in the app.
 * Every test uses a new account.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({DefaultCheckoutService.class, OrderingConfiguration.class})
class CheckoutServiceDatabaseTest {

    private final AccountId binay = newAccountId();
    private final StoreId store = newStoreId();
    private final Map<ProductId, Integer> shortOf = new ConcurrentHashMap<>();
    private final List<ReserveStockCommand> reserved = new ArrayList<>();

    @MockitoBean
    private StoreNetworkService stores;
    @MockitoBean
    private CartService carts;
    @MockitoBean
    private InventoryService inventory;
    @Autowired
    private CheckoutService checkoutService;
    @Autowired
    private MovableClock clock;
    @Autowired
    private JdbcTemplate jdbc;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        TestPostgres.register(registry, "ordering");
    }

    @BeforeEach
    void setUp() {
        clock.moveTo(NOW);
        when(stores.findServingStore(any())).thenReturn(Result.success(new ServingStore(store, "Indiranagar", 900)));
        when(inventory.reserveStock(any())).thenAnswer(call -> reserve(call.getArgument(0)));
        when(inventory.releaseReservation(any())).thenAnswer(call -> Result.success(reservation(call.getArgument(0),
                ReservationStatus.RELEASED)));
    }

    @Test
    void startCheckoutShouldHoldWholeCartAtTodaysPrices() {
        CartItemDetails milk = cartItem("Toned Milk", 2, "27");
        CartItemDetails bread = new CartItemDetails(new ProductId(UUID.randomUUID()), "Brown Bread", "400 g", 1, 3,
                rupees("48"), rupees("45"), rupees("48"), ItemAvailability.FEW_LEFT);
        cart(milk, bread);

        CheckoutDetails checkout = success(checkoutService.startCheckout(new StartCheckoutCommand(binay, HOME)));

        assertThat(checkout.storeId()).isEqualTo(store);
        assertThat(checkout.items()).containsExactly(
                new CheckoutItemDetails(milk.productId(), "Toned Milk", "500 ml", 2, rupees("27"), rupees("54"),
                        false),
                new CheckoutItemDetails(bread.productId(), "Brown Bread", "400 g", 1, rupees("48"), rupees("48"),
                        true));
        assertThat(checkout.total()).isEqualTo(rupees("102"));
        assertThat(checkout.pricesChanged()).isTrue();
        assertThat(checkout.deliveryAddress()).isEqualTo(HOME);
        assertThat(checkout.expiresAt()).isEqualTo(NOW.plus(Duration.ofMinutes(10)));
        assertThat(checkout.estimatedDeliveryTime()).isNull();
        assertThat(reserved).containsExactly(new ReserveStockCommand(store,
                List.of(new ReservationItem(milk.productId(), 2), new ReservationItem(bread.productId(), 1)),
                Duration.ofMinutes(10)));
        assertThat(status(checkout)).isEqualTo("OPEN");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ordering.checkout_items WHERE checkout_id = ?",
                Integer.class, checkout.id().value())).isEqualTo(2);
    }

    @Test
    void startCheckoutWhenNoStoreServesAddressShouldRefuse() {
        cart(cartItem("Toned Milk", 1, "27"));
        Instant opensAt = NOW.plus(Duration.ofHours(2));
        when(stores.findServingStore(any()))
                .thenReturn(Result.failure(new ServiceabilityFailure.NotServiceable()))
                .thenReturn(Result.failure(new ServiceabilityFailure.StoreClosed(store, "Indiranagar", opensAt)));

        assertThat(failure(checkoutService.startCheckout(new StartCheckoutCommand(binay, HOME))))
                .isEqualTo(new CheckoutFailure.NotServiceable());
        assertThat(failure(checkoutService.startCheckout(new StartCheckoutCommand(binay, HOME))))
                .isEqualTo(new CheckoutFailure.StoreClosed(opensAt));
        assertNothingHeld();
    }

    @Test
    void startCheckoutWhenCartCannotBeOrderedShouldRefuse() {
        CartItemDetails milk = cartItem("Toned Milk", 6, "27");
        CartItemDetails eggs = new CartItemDetails(new ProductId(UUID.randomUUID()), "Eggs", "6 pcs", 1, null, null,
                rupees("60"), null, ItemAvailability.NO_LONGER_SOLD);

        when(carts.getCart(binay)).thenReturn(CartDetails.none());
        assertThat(failure(checkoutService.startCheckout(new StartCheckoutCommand(binay, HOME))))
                .isEqualTo(new CheckoutFailure.CartEmpty());

        StoreId otherStore = newStoreId();
        when(carts.getCart(binay)).thenReturn(new CartDetails(otherStore, List.of(milk), rupees("162"), false,
                false));
        assertThat(failure(checkoutService.startCheckout(new StartCheckoutCommand(binay, HOME))))
                .isEqualTo(new CheckoutFailure.CartForAnotherStore(otherStore, store));

        cart(milk, eggs);
        assertThat(failure(checkoutService.startCheckout(new StartCheckoutCommand(binay, HOME))))
                .isEqualTo(new CheckoutFailure.NoLongerSold(List.of(eggs.productId())));

        cart(milk);
        assertThat(failure(checkoutService.startCheckout(new StartCheckoutCommand(binay, HOME))))
                .isEqualTo(new CheckoutFailure.AboveMaxPerOrder(
                        List.of(new CheckoutFailure.ProductLimit(milk.productId(), 6, 5))));
        assertNothingHeld();
    }

    @Test
    void startCheckoutWhenStockIsShortShouldChangeNothingAndKeepPreviousOpen() {
        CartItemDetails milk = cartItem("Toned Milk", 2, "27");
        CartItemDetails bread = cartItem("Brown Bread", 3, "45");
        cart(milk, bread);
        CheckoutDetails previous = success(checkoutService.startCheckout(new StartCheckoutCommand(binay, HOME)));
        shortOf.put(bread.productId(), 1);

        assertThat(failure(checkoutService.startCheckout(new StartCheckoutCommand(binay, HOME))))
                .isEqualTo(new CheckoutFailure.OutOfStock(
                        List.of(new CheckoutFailure.Shortage(bread.productId(), 3, 1))));

        assertThat(status(previous)).isEqualTo("OPEN");
        assertThat(checkoutsOf(binay)).isEqualTo(1);
    }

    @Test
    void startCheckoutWhenOneIsOpenShouldReplaceItAndReleaseUnits() {
        cart(cartItem("Toned Milk", 2, "27"));
        CheckoutDetails first = success(checkoutService.startCheckout(new StartCheckoutCommand(binay, HOME)));
        clock.moveBy(Duration.ofMinutes(1));

        CheckoutDetails second = success(checkoutService.startCheckout(new StartCheckoutCommand(binay, HOME)));

        assertThat(second.id()).isNotEqualTo(first.id());
        assertThat(status(first)).isEqualTo("REPLACED");
        assertThat(status(second)).isEqualTo("OPEN");
        verify(inventory).releaseReservation(reservationOf(first));
        verify(inventory, never()).releaseReservation(reservationOf(second));
    }

    @Test
    void startCheckoutWhenStartedAtOnceShouldLeaveOneOpen() throws Exception {
        cart(cartItem("Toned Milk", 2, "27"));
        int devices = 4;
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(devices);
        List<Future<Result<CheckoutDetails, CheckoutFailure>>> results = new ArrayList<>();
        List<CheckoutFailure> failures = new ArrayList<>();
        try {
            for (int i = 0; i < devices; i++) {
                Callable<Result<CheckoutDetails, CheckoutFailure>> checkout = () -> {
                    start.await();
                    return checkoutService.startCheckout(new StartCheckoutCommand(binay, HOME));
                };
                results.add(pool.submit(checkout));
            }
            start.countDown();
            for (Future<Result<CheckoutDetails, CheckoutFailure>> result : results) {
                result.get(30, TimeUnit.SECONDS).fold(checkout -> null, failures::add);
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(failures).hasSizeLessThan(devices).containsOnly(new CheckoutFailure.CheckoutInProgress());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ordering.checkouts WHERE account_id = ? AND status = 'OPEN'",
                Integer.class, binay.value())).isEqualTo(1);
    }

    private void cart(CartItemDetails... items) {
        Money total = List.of(items).stream().filter(CartItemDetails::canBeBought).map(CartItemDetails::lineTotal)
                .reduce(rupees("0"), Money::add);
        when(carts.getCart(binay)).thenReturn(new CartDetails(store, List.of(items), total, false, false));
    }

    private Result<ReservationDetails, ReserveStockFailure> reserve(ReserveStockCommand command) {
        synchronized (reserved) {
            reserved.add(command);
        }
        List<ReserveStockFailure.Shortage> shortages = command.items().stream()
                .filter(item -> shortOf.containsKey(item.productId()))
                .map(item -> new ReserveStockFailure.Shortage(item.productId(), item.quantity(),
                        shortOf.get(item.productId())))
                .toList();
        if (!shortages.isEmpty()) {
            return Result.failure(new ReserveStockFailure.NotEnoughStock(shortages));
        }
        Instant now = clock.instant();
        return Result.success(new ReservationDetails(new ReservationId(UUID.randomUUID()), command.storeId(),
                command.items(), ReservationStatus.ACTIVE, now, now.plus(command.holdFor()), null));
    }

    private ReservationDetails reservation(ReservationId id, ReservationStatus status) {
        return new ReservationDetails(id, store, List.of(), status, NOW, NOW.plus(Duration.ofMinutes(10)), NOW);
    }

    private void assertNothingHeld() {
        verify(inventory, never()).reserveStock(any());
        assertThat(checkoutsOf(binay)).isZero();
    }

    private int checkoutsOf(AccountId accountId) {
        return jdbc.queryForObject("SELECT count(*) FROM ordering.checkouts WHERE account_id = ?", Integer.class,
                accountId.value());
    }

    private String status(CheckoutDetails checkout) {
        return jdbc.queryForObject("SELECT status FROM ordering.checkouts WHERE id = ?", String.class,
                checkout.id().value());
    }

    private ReservationId reservationOf(CheckoutDetails checkout) {
        return new ReservationId(jdbc.queryForObject("SELECT reservation_id FROM ordering.checkouts WHERE id = ?",
                UUID.class, checkout.id().value()));
    }

    static CheckoutDetails success(Result<CheckoutDetails, CheckoutFailure> result) {
        return result.fold(checkout -> checkout, failure -> {
            throw new AssertionError("Failed: " + failure);
        });
    }

    private static CheckoutFailure failure(Result<CheckoutDetails, CheckoutFailure> result) {
        return result.fold(checkout -> {
            throw new AssertionError("Did not fail: " + checkout);
        }, failure -> failure);
    }
}