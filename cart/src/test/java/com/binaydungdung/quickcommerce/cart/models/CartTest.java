package com.binaydungdung.quickcommerce.cart.models;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.UUID;

import static com.binaydungdung.quickcommerce.cart.TestCart.NOW;
import static com.binaydungdung.quickcommerce.cart.TestCart.rupees;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CartTest {

    private static final UUID STORE = UUID.randomUUID();
    private static final UUID MILK = UUID.randomUUID();

    private final Cart cart = Cart.start(UUID.randomUUID(), STORE, NOW);

    @Test
    void createShouldReturnEmptyCartForStore() {
        assertThat(cart.getId()).isNotNull();
        assertThat(cart.getStoreId()).isEqualTo(STORE);
        assertThat(cart.getItems()).isEmpty();
        assertThat(cart.getCreatedAt()).isEqualTo(NOW);
        assertThat(cart.getUpdatedAt()).isEqualTo(NOW);
    }

    @Test
    void setItemWhenItemExistsShouldChangeQuantityAndPriceButKeepAddedAt() {
        cart.setItem(MILK, "Toned Milk", "500 ml", 1, rupees("27"), NOW);
        cart.setItem(MILK, "Toned Milk", "1 l", 3, rupees("29.50"), NOW.plus(Duration.ofMinutes(5)));

        CartItem item = cart.getItems().get(MILK);
        assertThat(item.getQuantity()).isEqualTo(3);
        assertThat(item.getPackSize()).isEqualTo("1 l");
        assertThat(item.getPrice()).isEqualTo(rupees("29.50"));
        assertThat(item.getAddedAt()).isEqualTo(NOW);
        assertThat(cart.getUpdatedAt()).isEqualTo(NOW.plus(Duration.ofMinutes(5)));
    }

    @Test
    void moveToWhenAnotherStoreShouldKeepItems() {
        UUID otherStore = UUID.randomUUID();
        cart.setItem(MILK, "Toned Milk", "500 ml", 2, rupees("27"), NOW);

        cart.moveTo(otherStore, NOW.plusSeconds(60));

        assertThat(cart.getStoreId()).isEqualTo(otherStore);
        assertThat(cart.getItems()).containsOnlyKeys(MILK);
        assertThat(cart.getUpdatedAt()).isEqualTo(NOW.plusSeconds(60));
    }

    @Test
    void moveToWhenSameStoreShouldChangeNothing() {
        cart.moveTo(STORE, NOW.plusSeconds(60));

        assertThat(cart.getUpdatedAt()).isEqualTo(NOW);
    }

    @Test
    void removeItemWhenItemIsMissingShouldChangeNothing() {
        cart.setItem(MILK, "Toned Milk", "500 ml", 2, rupees("27"), NOW);

        assertThat(cart.removeItem(UUID.randomUUID(), NOW.plusSeconds(60))).isFalse();
        assertThat(cart.getUpdatedAt()).isEqualTo(NOW);
        assertThat(cart.removeItem(MILK, NOW.plusSeconds(60))).isTrue();
        assertThat(cart.getItems()).isEmpty();
        assertThat(cart.getUpdatedAt()).isEqualTo(NOW.plusSeconds(60));
    }

    @Test
    void hasRoomForWhenCartIsFullShouldRefuseNewProductButAllowExistingOne() {
        for (int i = 0; i < Cart.MAX_ITEMS; i++) {
            cart.setItem(i == 0 ? MILK : UUID.randomUUID(), "Product " + i, "1 pc", 1, rupees("10"), NOW);
        }
        UUID oneMore = UUID.randomUUID();

        assertThat(cart.hasRoomFor(oneMore)).isFalse();
        assertThatThrownBy(() -> cart.setItem(oneMore, "One more", "1 pc", 1, rupees("10"), NOW))
                .isInstanceOf(IllegalStateException.class);
        assertThat(cart.hasRoomFor(MILK)).isTrue();
        cart.setItem(MILK, "Toned Milk", "500 ml", 2, rupees("27"), NOW);
        assertThat(cart.getItems()).hasSize(Cart.MAX_ITEMS);
    }

    @Test
    void setItemWhenQuantityIsBelowOneShouldThrowException() {
        assertThatThrownBy(() -> cart.setItem(MILK, "Toned Milk", "500 ml", 0, rupees("27"), NOW))
                .isInstanceOf(IllegalArgumentException.class);
    }
}