package com.binaydungdung.quickcommerce.liveupdates.services;

import com.binaydungdung.quickcommerce.delivery.api.DeliveryStatus;
import com.binaydungdung.quickcommerce.delivery.api.DeliveryTracking;
import com.binaydungdung.quickcommerce.liveupdates.dtos.DeliveryUpdate;
import com.binaydungdung.quickcommerce.liveupdates.dtos.OrderEndUpdate;
import com.binaydungdung.quickcommerce.liveupdates.dtos.OrderUpdate;
import com.binaydungdung.quickcommerce.liveupdates.dtos.RiderLocationUpdate;
import com.binaydungdung.quickcommerce.shared.domain.geo.GeoPoint;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static com.binaydungdung.quickcommerce.liveupdates.TestLiveUpdates.ORDER;
import static com.binaydungdung.quickcommerce.liveupdates.TestLiveUpdates.OTHER_RIDER;
import static com.binaydungdung.quickcommerce.liveupdates.TestLiveUpdates.RIDER;
import static com.binaydungdung.quickcommerce.liveupdates.TestLiveUpdates.assignedAt;
import static com.binaydungdung.quickcommerce.liveupdates.TestLiveUpdates.delivery;
import static com.binaydungdung.quickcommerce.liveupdates.TestLiveUpdates.deliveryChanged;
import static com.binaydungdung.quickcommerce.liveupdates.TestLiveUpdates.location;
import static com.binaydungdung.quickcommerce.liveupdates.TestLiveUpdates.orderChanged;
import static com.binaydungdung.quickcommerce.liveupdates.TestLiveUpdates.pickedUpAt;
import static com.binaydungdung.quickcommerce.liveupdates.TestLiveUpdates.progress;
import static com.binaydungdung.quickcommerce.ordering.api.OrderStatus.CANCELLED;
import static com.binaydungdung.quickcommerce.ordering.api.OrderStatus.CONFIRMED;
import static com.binaydungdung.quickcommerce.ordering.api.OrderStatus.DELIVERED;
import static com.binaydungdung.quickcommerce.ordering.api.OrderStatus.OUT_FOR_DELIVERY;
import static com.binaydungdung.quickcommerce.ordering.api.OrderStatus.PACKED;
import static com.binaydungdung.quickcommerce.ordering.api.OrderStatus.PICKING;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

class OrderViewTest {

    private final OrderView view = new OrderView(ORDER);

    @Test
    void renderWhenSnapshotIsBeforePackingShouldSendOnlyOrder() {
        assertThat(view.render(new OrderSnapshot(progress(CONFIRMED, PICKING), null))).singleElement()
                .satisfies(event -> {
                    assertThat(event.name()).isEqualTo("order");
                    assertThat(event.id()).isEqualTo("2.0");
                    OrderUpdate order = (OrderUpdate) event.data();
                    assertThat(order.orderId()).isEqualTo(ORDER);
                    assertThat(order.status()).isEqualTo(PICKING);
                    assertThat(order.history()).extracting(OrderUpdate.Step::status)
                            .containsExactly(CONFIRMED, PICKING);
                });
        assertThat(view.finished()).isFalse();
    }

    @Test
    void renderWhenSnapshotHasRiderOnTheWayShouldSendOrderDeliveryAndLocation() {
        Instant located = pickedUpAt().plus(Duration.ofSeconds(30));
        OrderSnapshot snapshot = new OrderSnapshot(progress(CONFIRMED, PICKING, PACKED, OUT_FOR_DELIVERY),
                new DeliveryTracking(delivery(DeliveryStatus.PICKED_UP, RIDER, 2), new GeoPoint(12.95, 77.63),
                        located));

        assertThat(view.render(snapshot)).extracting(LiveEvent::name, LiveEvent::id)
                .containsExactly(tuple("order", "4.0"),
                        tuple("delivery", "4.3"),
                        tuple("rider-location", "4.3"));
        assertThat(OrderView.positionOf(snapshot)).isEqualTo("4.3");
        assertThat(OrderView.isFinished(snapshot)).isFalse();
    }

    @Test
    void renderWhenEventIsNotNewerThanSnapshotShouldDropIt() {
        view.render(new OrderSnapshot(progress(CONFIRMED, PICKING, PACKED),
                new DeliveryTracking(delivery(DeliveryStatus.ASSIGNED, RIDER, 1), null, null)));

        assertThat(view.render(orderChanged(CONFIRMED, PICKING))).isEmpty();
        assertThat(view.render(orderChanged(CONFIRMED, PICKING, PACKED))).isEmpty();
        assertThat(view.render(deliveryChanged(DeliveryStatus.WAITING_FOR_RIDER, null, null, 0))).isEmpty();
        assertThat(view.render(deliveryChanged(DeliveryStatus.ASSIGNED, RIDER, null, 1))).isEmpty();
        assertThat(view.render(deliveryChanged(DeliveryStatus.PICKED_UP, RIDER, null, 2))).singleElement()
                .satisfies(event -> {
                    assertThat(event.name()).isEqualTo("delivery");
                    assertThat(event.id()).isEqualTo("3.3");
                    assertThat(((DeliveryUpdate) event.data()).status()).isEqualTo(DeliveryStatus.PICKED_UP);
                });
    }

    @Test
    void renderWhenEventIsAboutAnotherOrderShouldDropIt() {
        view.render(new OrderSnapshot(progress(CONFIRMED), null));

        assertThat(view.render(new Object())).isEmpty();
        assertThat(view.render(location(RIDER, 12.95, 77.63, pickedUpAt()))).isEmpty();
        OrderView other = new OrderView(UUID.randomUUID());
        assertThat(other.render(orderChanged(CONFIRMED, PICKING))).isEmpty();
    }

    @Test
    void renderLocationShouldShowOnlyNewerPointsOfRiderWhoPickedUpOrder() {
        view.render(new OrderSnapshot(progress(CONFIRMED, PICKING, PACKED),
                new DeliveryTracking(delivery(DeliveryStatus.ASSIGNED, RIDER, 1), null, null)));
        Instant first = pickedUpAt().plus(Duration.ofSeconds(5));

        assertThat(view.render(location(RIDER, 12.95, 77.63, first))).as("not picked up yet").isEmpty();
        view.render(deliveryChanged(DeliveryStatus.PICKED_UP, RIDER, null, 2));
        assertThat(view.render(location(OTHER_RIDER, 12.95, 77.63, first))).as("another rider").isEmpty();
        assertThat(view.render(location(RIDER, 12.95, 77.63, assignedAt().minusSeconds(1))))
                .as("from before the rider had the order").isEmpty();
        assertThat(view.render(location(RIDER, 12.951, 77.631, first))).singleElement().satisfies(event -> {
            assertThat(event.name()).isEqualTo("rider-location");
            assertThat(event.data()).isEqualTo(new RiderLocationUpdate(12.951, 77.631, first));
        });
        assertThat(view.render(location(RIDER, 12.94, 77.62, first.minusSeconds(4)))).as("older").isEmpty();
        assertThat(view.render(location(RIDER, 12.951, 77.631, first))).as("the same again").isEmpty();
    }

    @Test
    void finishedWhenDeliveredShouldWaitForDeliveryToBeDeliveredToo() {
        view.render(new OrderSnapshot(progress(CONFIRMED, PICKING, PACKED, OUT_FOR_DELIVERY),
                new DeliveryTracking(delivery(DeliveryStatus.PICKED_UP, RIDER, 2), null, null)));

        view.render(orderChanged(CONFIRMED, PICKING, PACKED, OUT_FOR_DELIVERY, DELIVERED));
        assertThat(view.finished()).isFalse();
        view.render(deliveryChanged(DeliveryStatus.DELIVERED, RIDER, null, 3));

        assertThat(view.finished()).isTrue();
        assertThat(view.lastEvent()).isEqualTo(new LiveEvent("end", "5.4", new OrderEndUpdate(DELIVERED)));
    }

    @Test
    void finishedWhenCancelledShouldBeTrueAtOnce() {
        OrderSnapshot snapshot = new OrderSnapshot(progress(CONFIRMED, CANCELLED), null);

        view.render(snapshot);

        assertThat(view.finished()).isTrue();
        assertThat(OrderView.isFinished(snapshot)).isTrue();
        assertThat(view.lastEvent().data()).isEqualTo(new OrderEndUpdate(CANCELLED));
    }
}
