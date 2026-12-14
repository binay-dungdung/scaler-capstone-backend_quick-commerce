package com.binaydungdung.quickcommerce.liveupdates.services;

import com.binaydungdung.quickcommerce.delivery.api.DeliveryStatus;
import com.binaydungdung.quickcommerce.liveupdates.dtos.StoreDeliveryUpdate;
import com.binaydungdung.quickcommerce.liveupdates.dtos.StoreOrderUpdate;
import com.binaydungdung.quickcommerce.ordering.api.PaymentMethod;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.UUID;

import static com.binaydungdung.quickcommerce.liveupdates.TestLiveUpdates.ORDER;
import static com.binaydungdung.quickcommerce.liveupdates.TestLiveUpdates.RIDER;
import static com.binaydungdung.quickcommerce.liveupdates.TestLiveUpdates.STORE;
import static com.binaydungdung.quickcommerce.liveupdates.TestLiveUpdates.deliveryChanged;
import static com.binaydungdung.quickcommerce.liveupdates.TestLiveUpdates.orderChanged;
import static com.binaydungdung.quickcommerce.ordering.api.OrderStatus.CONFIRMED;
import static com.binaydungdung.quickcommerce.ordering.api.OrderStatus.PICKING;
import static org.assertj.core.api.Assertions.assertThat;

class StoreOrdersViewTest {

    private final StoreOrdersView view = new StoreOrdersView(STORE);

    @Test
    void renderWhenOrderIsPlacedOrMovedShouldSendSummary() {
        assertThat(view.render(orderChanged(CONFIRMED, PICKING))).singleElement().satisfies(event -> {
            assertThat(event.name()).isEqualTo("order");
            StoreOrderUpdate order = (StoreOrderUpdate) event.data();
            assertThat(order.orderId()).isEqualTo(ORDER);
            assertThat(order.status()).isEqualTo(PICKING);
            assertThat(order.previousStatus()).isEqualTo(CONFIRMED);
            assertThat(order.changes()).isEqualTo(2);
            assertThat(order.units()).isEqualTo(2);
            assertThat(order.paymentMethod()).isEqualTo(PaymentMethod.CASH_ON_DELIVERY);
            assertThat(order.total().amount()).isEqualByComparingTo(new BigDecimal("54.00"));
        });
    }

    @Test
    void renderWhenDeliveryChangesShouldSendItWithRider() {
        assertThat(view.render(deliveryChanged(DeliveryStatus.ASSIGNED, RIDER, null, 1))).singleElement()
                .satisfies(event -> {
                    assertThat(event.name()).isEqualTo("delivery");
                    StoreDeliveryUpdate delivery = (StoreDeliveryUpdate) event.data();
                    assertThat(delivery.riderId()).isEqualTo(RIDER);
                    assertThat(delivery.version()).isEqualTo(1);
                });
    }

    @Test
    void renderWhenEventIsOldOrFromAnotherStoreShouldDropIt() {
        view.render(orderChanged(CONFIRMED, PICKING));
        view.render(deliveryChanged(DeliveryStatus.ASSIGNED, RIDER, null, 1));

        assertThat(view.render(orderChanged(CONFIRMED))).isEmpty();
        assertThat(view.render(orderChanged(CONFIRMED, PICKING))).isEmpty();
        assertThat(view.render(deliveryChanged(DeliveryStatus.WAITING_FOR_RIDER, null, null, 0))).isEmpty();
        assertThat(new StoreOrdersView(UUID.randomUUID()).render(orderChanged(CONFIRMED))).isEmpty();
    }
}
