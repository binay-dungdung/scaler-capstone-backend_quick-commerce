package com.binaydungdung.quickcommerce.cart.api;

import com.binaydungdung.quickcommerce.catalog.api.ProductId;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static com.binaydungdung.quickcommerce.cart.TestCart.newAccountId;
import static com.binaydungdung.quickcommerce.cart.TestCart.newStoreId;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SetItemQuantityCommandTest {

    private static final ProductId MILK = new ProductId(UUID.randomUUID());

    @Test
    void createWhenQuantityOutsideOneToFiftyShouldThrowException() {
        assertThat(new SetItemQuantityCommand(newAccountId(), newStoreId(), MILK, 1).quantity()).isEqualTo(1);
        assertThat(new SetItemQuantityCommand(newAccountId(), newStoreId(), MILK, 50).quantity()).isEqualTo(50);
        assertThatThrownBy(() -> new SetItemQuantityCommand(newAccountId(), newStoreId(), MILK, 0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SetItemQuantityCommand(newAccountId(), newStoreId(), MILK, 51))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void createWhenAnyIdIsNullShouldThrowException() {
        assertThatThrownBy(() -> new SetItemQuantityCommand(null, newStoreId(), MILK, 1))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new SetItemQuantityCommand(newAccountId(), null, MILK, 1))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new SetItemQuantityCommand(newAccountId(), newStoreId(), null, 1))
                .isInstanceOf(NullPointerException.class);
    }
}