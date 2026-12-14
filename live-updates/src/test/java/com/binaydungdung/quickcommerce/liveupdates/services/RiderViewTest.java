package com.binaydungdung.quickcommerce.liveupdates.services;

import com.binaydungdung.quickcommerce.delivery.api.DeliveryStatus;
import com.binaydungdung.quickcommerce.liveupdates.dtos.RiderDeliveryUpdate;
import org.junit.jupiter.api.Test;

import static com.binaydungdung.quickcommerce.liveupdates.TestLiveUpdates.ORDER;
import static com.binaydungdung.quickcommerce.liveupdates.TestLiveUpdates.OTHER_RIDER;
import static com.binaydungdung.quickcommerce.liveupdates.TestLiveUpdates.RIDER;
import static com.binaydungdung.quickcommerce.liveupdates.TestLiveUpdates.delivery;
import static com.binaydungdung.quickcommerce.liveupdates.TestLiveUpdates.deliveryChanged;
import static org.assertj.core.api.Assertions.assertThat;

class RiderViewTest {

    private final RiderView view = new RiderView(RIDER);

    @Test
    void renderWhenSnapshotHasNoDeliveryShouldSendNone() {
        assertThat(view.render(new RiderSnapshot(null))).singleElement().satisfies(event -> {
            assertThat(event.name()).isEqualTo("current-delivery");
            assertThat(event.data()).isEqualTo(RiderDeliveryUpdate.none());
        });
    }

    @Test
    void renderWhenGivenOrderShouldSendItUntilDelivered() {
        view.render(new RiderSnapshot(null));

        assertThat(view.render(deliveryChanged(DeliveryStatus.ASSIGNED, RIDER, null, 1))).singleElement()
                .satisfies(event -> {
                    RiderDeliveryUpdate.Delivery delivery = ((RiderDeliveryUpdate) event.data()).delivery();
                    assertThat(delivery.orderId()).isEqualTo(ORDER);
                    assertThat(delivery.status()).isEqualTo(DeliveryStatus.ASSIGNED);
                });
        assertThat(view.render(deliveryChanged(DeliveryStatus.PICKED_UP, RIDER, null, 2))).singleElement()
                .satisfies(event -> assertThat(((RiderDeliveryUpdate) event.data()).delivery().status())
                        .isEqualTo(DeliveryStatus.PICKED_UP));
        assertThat(view.render(deliveryChanged(DeliveryStatus.DELIVERED, RIDER, null, 3))).singleElement()
                .satisfies(event -> assertThat(event.data()).isEqualTo(RiderDeliveryUpdate.none()));
    }

    @Test
    void renderWhenOrderIsGivenBackShouldSendNone() {
        view.render(new RiderSnapshot(delivery(DeliveryStatus.ASSIGNED, RIDER, 1)));

        assertThat(view.render(deliveryChanged(DeliveryStatus.WAITING_FOR_RIDER, null, RIDER, 2))).singleElement()
                .satisfies(event -> assertThat(event.data()).isEqualTo(RiderDeliveryUpdate.none()));
    }

    @Test
    void renderWhenEventIsOldOrAboutAnotherRiderShouldDropIt() {
        view.render(new RiderSnapshot(delivery(DeliveryStatus.PICKED_UP, RIDER, 2)));

        assertThat(view.render(deliveryChanged(DeliveryStatus.ASSIGNED, RIDER, null, 1))).isEmpty();
        assertThat(view.render(deliveryChanged(DeliveryStatus.PICKED_UP, RIDER, null, 2))).isEmpty();

        RiderView other = new RiderView(OTHER_RIDER);
        other.render(new RiderSnapshot(null));
        assertThat(other.render(deliveryChanged(DeliveryStatus.ASSIGNED, RIDER, null, 1))).isEmpty();
    }
}
