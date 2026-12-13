package com.binaydungdung.quickcommerce.ordering.api;

import com.binaydungdung.quickcommerce.shared.domain.geo.GeoPoint;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static com.binaydungdung.quickcommerce.ordering.TestOrdering.HOME;
import static com.binaydungdung.quickcommerce.ordering.TestOrdering.newAccountId;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OrderingCommandsTest {

    private static final GeoPoint INDIRANAGAR = new GeoPoint(12.9716, 77.6412);

    @Test
    void createAddressShouldTrimAndAllowOneToThreeHundredCharacters() {
        assertThat(new DeliveryAddress("  Flat 4B, Indiranagar  ", INDIRANAGAR).text())
                .isEqualTo("Flat 4B, Indiranagar");
        assertThat(new DeliveryAddress("x".repeat(300), INDIRANAGAR).text()).hasSize(300);

        assertThatThrownBy(() -> new DeliveryAddress("   ", INDIRANAGAR))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DeliveryAddress("x".repeat(301), INDIRANAGAR))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new DeliveryAddress("Flat 4B", null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    void createCommandsWhenValueIsMissingShouldThrowException() {
        CheckoutId checkoutId = new CheckoutId(UUID.randomUUID());

        assertThatThrownBy(() -> new StartCheckoutCommand(null, HOME)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new StartCheckoutCommand(newAccountId(), null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new PlaceOrderCommand(newAccountId(), null, PaymentMethod.CASH_ON_DELIVERY))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new PlaceOrderCommand(newAccountId(), checkoutId, null))
                .isInstanceOf(NullPointerException.class);
    }
}