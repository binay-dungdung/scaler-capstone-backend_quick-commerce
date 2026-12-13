package com.binaydungdung.quickcommerce.ordering.models;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static com.binaydungdung.quickcommerce.ordering.TestOrdering.HOME;
import static com.binaydungdung.quickcommerce.ordering.TestOrdering.NOW;
import static com.binaydungdung.quickcommerce.ordering.TestOrdering.rupees;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CheckoutTest {

    private static final Instant EXPIRES_AT = NOW.plus(Duration.ofMinutes(10));

    @Test
    void openShouldStayOpenUntilHoldRunsOut() {
        Checkout checkout = open(milk(2), bread(1));

        assertThat(checkout.isOpen()).isTrue();
        assertThat(checkout.total()).isEqualTo(rupees("99"));
        assertThat(checkout.getAddress().toDeliveryAddress()).isEqualTo(HOME);
        assertThat(checkout.hasRunOut(EXPIRES_AT.minusMillis(1))).isFalse();
        assertThat(checkout.hasRunOut(EXPIRES_AT)).isTrue();
    }

    @Test
    void markOrderedAndMarkReplacedShouldEndCheckoutOnce() {
        Checkout ordered = open(milk(1));
        ordered.markOrdered(NOW);
        Checkout replaced = open(milk(1));
        replaced.markReplaced(NOW);

        assertThat(ordered.getStatus()).isEqualTo(CheckoutStatus.ORDERED);
        assertThat(ordered.getEndedAt()).isEqualTo(NOW);
        assertThat(replaced.getStatus()).isEqualTo(CheckoutStatus.REPLACED);
        assertThatThrownBy(() -> ordered.markReplaced(NOW)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> replaced.markOrdered(NOW)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void openWhenItemsOrLaterExpiryMissingShouldThrowException() {
        assertThatThrownBy(() -> Checkout.open(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), List.of(),
                new Address(HOME), NOW, EXPIRES_AT)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Checkout.open(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                List.of(milk(1)), new Address(HOME), NOW, NOW)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new PricedItem(UUID.randomUUID(), "Toned Milk", "500 ml", 0, rupees("27")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    static Checkout open(PricedItem... items) {
        return Checkout.open(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), List.of(items),
                new Address(HOME), NOW, EXPIRES_AT);
    }

    static PricedItem milk(int quantity) {
        return new PricedItem(UUID.randomUUID(), "Toned Milk", "500 ml", quantity, rupees("27"));
    }

    static PricedItem bread(int quantity) {
        return new PricedItem(UUID.randomUUID(), "Brown Bread", "400 g", quantity, rupees("45"));
    }
}