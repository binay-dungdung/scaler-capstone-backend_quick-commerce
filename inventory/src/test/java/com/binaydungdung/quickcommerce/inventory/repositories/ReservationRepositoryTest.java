package com.binaydungdung.quickcommerce.inventory.repositories;

import com.binaydungdung.quickcommerce.inventory.api.ReservationStatus;
import com.binaydungdung.quickcommerce.inventory.models.Reservation;
import com.binaydungdung.quickcommerce.inventory.models.ReservedItem;
import com.binaydungdung.quickcommerce.shared.testing.TestPostgres;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static com.binaydungdung.quickcommerce.inventory.TestInventory.NOW;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class ReservationRepositoryTest {

    private static final Duration HOLD = Duration.ofMinutes(15);

    private final UUID store = UUID.randomUUID();

    @Autowired
    private ReservationRepository reservations;
    @Autowired
    private TestEntityManager entityManager;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        TestPostgres.register(registry, "inventory");
    }

    @BeforeEach
    void clear() {
        reservations.deleteAll();
    }

    @Test
    void saveShouldStoreItemsInOrder() {
        UUID milk = UUID.randomUUID();
        UUID bread = UUID.randomUUID();
        Reservation saved = reservations.saveAndFlush(Reservation.hold(store,
                List.of(new ReservedItem(milk, 2), new ReservedItem(bread, 1)), NOW, HOLD));

        Reservation found = reload(saved.getId());

        assertThat(found.getStoreId()).isEqualTo(store);
        assertThat(found.getItems()).extracting(ReservedItem::getProductId, ReservedItem::getQuantity)
                .containsExactly(tuple(milk, 2), tuple(bread, 1));
        assertThat(found.getStatus()).isEqualTo(ReservationStatus.ACTIVE);
        assertThat(found.getExpiresAt()).isEqualTo(NOW.plus(HOLD));
    }

    @Test
    void endWhenAlreadyEndedShouldChangeNothing() {
        UUID id = hold(NOW).getId();
        Instant later = NOW.plus(Duration.ofMinutes(1));

        assertThat(reservations.end(id, ReservationStatus.RELEASED, later)).isEqualTo(1);
        assertThat(reservations.end(id, ReservationStatus.EXPIRED, later)).isZero();

        Reservation found = reload(id);
        assertThat(found.getStatus()).isEqualTo(ReservationStatus.RELEASED);
        assertThat(found.getEndedAt()).isEqualTo(later);
    }

    @Test
    void endWhileHeldWhenHoldRanOutShouldChangeNothing() {
        UUID id = hold(NOW).getId();

        assertThat(reservations.endWhileHeld(id, ReservationStatus.PICKED, NOW.plus(HOLD))).isZero();
        assertThat(reservations.endWhileHeld(id, ReservationStatus.PICKED, NOW.plus(HOLD).minusNanos(1000)))
                .isEqualTo(1);
        assertThat(reload(id).getStatus()).isEqualTo(ReservationStatus.PICKED);
    }

    @Test
    void lockRunOutShouldLockOnlyActiveRunOutReservationsOldestFirst() {
        Reservation older = hold(NOW.minus(Duration.ofMinutes(30)));
        Reservation old = hold(NOW.minus(Duration.ofMinutes(20)));
        Reservation stillHeld = hold(NOW);
        Reservation released = hold(NOW.minus(Duration.ofMinutes(40)));
        reservations.end(released.getId(), ReservationStatus.RELEASED, NOW);

        List<UUID> locked = reservations.lockRunOut(NOW, 10);

        assertThat(locked).containsExactly(older.getId(), old.getId());
        assertThat(locked).doesNotContain(stillHeld.getId());
        assertThat(reservations.lockRunOut(NOW, 1)).containsExactly(older.getId());
    }

    @Test
    void endAllShouldEndManyReservations() {
        UUID first = hold(NOW).getId();
        UUID second = hold(NOW).getId();
        UUID released = hold(NOW).getId();
        reservations.end(released, ReservationStatus.RELEASED, NOW);

        assertThat(reservations.endAll(List.of(first, second, released), ReservationStatus.EXPIRED, NOW))
                .isEqualTo(2);
        assertThat(reload(first).getStatus()).isEqualTo(ReservationStatus.EXPIRED);
        assertThat(reload(released).getStatus()).isEqualTo(ReservationStatus.RELEASED);
    }

    private Reservation hold(Instant createdAt) {
        return reservations.saveAndFlush(Reservation.hold(store, List.of(new ReservedItem(UUID.randomUUID(), 1)),
                createdAt, HOLD));
    }

    private Reservation reload(UUID id) {
        entityManager.clear();
        return reservations.findById(id).orElseThrow();
    }
}