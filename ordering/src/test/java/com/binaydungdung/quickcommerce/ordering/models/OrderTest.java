package com.binaydungdung.quickcommerce.ordering.models;

import com.binaydungdung.quickcommerce.ordering.api.OrderStatus;
import com.binaydungdung.quickcommerce.ordering.api.PaymentMethod;
import com.binaydungdung.quickcommerce.ordering.api.StatusChangeSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static com.binaydungdung.quickcommerce.ordering.TestOrdering.HOME;
import static com.binaydungdung.quickcommerce.ordering.TestOrdering.NOW;
import static com.binaydungdung.quickcommerce.ordering.TestOrdering.rupees;
import static com.binaydungdung.quickcommerce.ordering.models.CheckoutTest.bread;
import static com.binaydungdung.quickcommerce.ordering.models.CheckoutTest.milk;
import static com.binaydungdung.quickcommerce.ordering.models.CheckoutTest.open;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.groups.Tuple.tuple;

class OrderTest {

    private static final Instant LATER = NOW.plus(Duration.ofMinutes(3));
    private static final UUID STAFF = UUID.fromString("0f3c9a52-7d1e-4b6a-8c2f-5e9d1a7b3c40");

    @Test
    void placeShouldConfirmWithCheckoutItemsAddressAndReservation() {
        Checkout checkout = open(milk(2), bread(1));

        Order order = Order.place(checkout, PaymentMethod.CASH_ON_DELIVERY, NOW);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);
        assertThat(order.getAccountId()).isEqualTo(checkout.getAccountId());
        assertThat(order.getStoreId()).isEqualTo(checkout.getStoreId());
        assertThat(order.getCheckoutId()).isEqualTo(checkout.getId());
        assertThat(order.getReservationId()).isEqualTo(checkout.getReservationId());
        assertThat(order.getItems()).extracting(PricedItem::getProductName, PricedItem::getQuantity)
                .containsExactly(tuple("Toned Milk", 2), tuple("Brown Bread", 1));
        assertThat(order.total()).isEqualTo(rupees("99"));
        assertThat(order.getAddress().toDeliveryAddress()).isEqualTo(HOME);
        assertThat(order.getPlacedAt()).isEqualTo(NOW);
        assertThat(order.getHistory())
                .extracting(StatusChange::getStatus, StatusChange::getSource, StatusChange::getChangedBy)
                .containsExactly(tuple(OrderStatus.CONFIRMED, StatusChangeSource.CUSTOMER, checkout.getAccountId()));
    }

    @Test
    void placeWhenOnlineShouldWaitForPaymentToConfirmOrCancel() {
        Order order = Order.place(open(milk(1)), PaymentMethod.ONLINE, NOW);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.PAYMENT_PENDING);
        assertThat(order.isPaidOnline()).isTrue();
        assertThat(order.getHistory()).extracting(StatusChange::getStatus).containsExactly(OrderStatus.PAYMENT_PENDING);
        assertThat(order.canMoveTo(OrderStatus.CONFIRMED)).isTrue();
        assertThat(order.canMoveTo(OrderStatus.CANCELLED)).isTrue();
        assertThat(order.canMoveTo(OrderStatus.PICKING)).isFalse();

        order.moveTo(OrderStatus.CONFIRMED, LATER, StatusChangeSource.PAYMENT, null);

        assertThat(order.getHistory())
                .extracting(StatusChange::getStatus, StatusChange::getChangedAt, StatusChange::getSource,
                        StatusChange::getChangedBy)
                .containsExactly(tuple(OrderStatus.PAYMENT_PENDING, NOW, StatusChangeSource.CUSTOMER,
                                order.getAccountId()),
                        tuple(OrderStatus.CONFIRMED, LATER, StatusChangeSource.PAYMENT, null));
        assertThat(order.canMoveTo(OrderStatus.PAYMENT_PENDING)).isFalse();
    }

    @Test
    void moveToShouldNameAccountForPeopleAndNoneForPayment() {
        Order byStore = Order.place(open(milk(1)), PaymentMethod.CASH_ON_DELIVERY, NOW);
        Order byPayment = Order.place(open(milk(1)), PaymentMethod.ONLINE, NOW);

        assertThatThrownBy(() -> byStore.moveTo(OrderStatus.PICKING, LATER, StatusChangeSource.STORE, null))
                .hasMessage("STORE change needs the account that made it");
        assertThatThrownBy(() -> byPayment.moveTo(OrderStatus.CONFIRMED, LATER, StatusChangeSource.PAYMENT, STAFF))
                .hasMessage("a payment's change has no account");
    }

    @Test
    void placeWhenCashOnDeliveryShouldNeverWaitForPayment() {
        Order order = Order.place(open(milk(1)), PaymentMethod.CASH_ON_DELIVERY, NOW);

        assertThat(order.isPaidOnline()).isFalse();
        assertThat(order.canMoveTo(OrderStatus.PAYMENT_PENDING)).isFalse();
    }

    @Test
    void moveToShouldMoveOneStepAtATimeAndKeepHistory() {
        Order order = Order.place(open(milk(1)), PaymentMethod.CASH_ON_DELIVERY, NOW);

        order.moveTo(OrderStatus.PICKING, LATER, StatusChangeSource.STORE, STAFF);
        order.moveTo(OrderStatus.PACKED, LATER, StatusChangeSource.STORE, STAFF);
        order.moveTo(OrderStatus.OUT_FOR_DELIVERY, LATER, StatusChangeSource.STORE, STAFF);
        order.moveTo(OrderStatus.DELIVERED, LATER, StatusChangeSource.STORE, STAFF);

        assertThat(order.getStatus()).isEqualTo(OrderStatus.DELIVERED);
        assertThat(order.getUpdatedAt()).isEqualTo(LATER);
        assertThat(order.getHistory()).extracting(StatusChange::getStatus).containsExactly(OrderStatus.CONFIRMED,
                OrderStatus.PICKING, OrderStatus.PACKED, OrderStatus.OUT_FOR_DELIVERY, OrderStatus.DELIVERED);
        assertThat(order.getHistory()).extracting(StatusChange::getChangedAt).containsExactly(NOW, LATER, LATER,
                LATER, LATER);
    }

    @Test
    void canMoveToWhenCancelledShouldBeAllowedOnlyBeforePacked() {
        Order confirmed = Order.place(open(milk(1)), PaymentMethod.CASH_ON_DELIVERY, NOW);
        Order picking = Order.place(open(milk(1)), PaymentMethod.CASH_ON_DELIVERY, NOW);
        picking.moveTo(OrderStatus.PICKING, LATER, StatusChangeSource.STORE, STAFF);
        Order packed = Order.place(open(milk(1)), PaymentMethod.CASH_ON_DELIVERY, NOW);
        packed.moveTo(OrderStatus.PICKING, LATER, StatusChangeSource.STORE, STAFF);
        packed.moveTo(OrderStatus.PACKED, LATER, StatusChangeSource.STORE, STAFF);

        assertThat(confirmed.canMoveTo(OrderStatus.CANCELLED)).isTrue();
        assertThat(picking.canMoveTo(OrderStatus.CANCELLED)).isTrue();
        assertThat(packed.canMoveTo(OrderStatus.CANCELLED)).isFalse();
    }

    @Test
    void canMoveToWhenSkippingOrGoingBackShouldReturnFalse() {
        Order order = Order.place(open(milk(1)), PaymentMethod.CASH_ON_DELIVERY, NOW);
        order.moveTo(OrderStatus.PICKING, LATER, StatusChangeSource.STORE, STAFF);

        assertThat(order.canMoveTo(OrderStatus.OUT_FOR_DELIVERY)).isFalse();
        assertThat(order.canMoveTo(OrderStatus.CONFIRMED)).isFalse();
        assertThat(order.canMoveTo(OrderStatus.PICKING)).isFalse();
        assertThatThrownBy(() -> order.moveTo(OrderStatus.DELIVERED, LATER, StatusChangeSource.STORE, STAFF))
                .isInstanceOf(IllegalStateException.class);
        assertThat(order.getHistory()).hasSize(2);
    }

    @ParameterizedTest
    @EnumSource(value = OrderStatus.class, names = {"DELIVERED", "CANCELLED"})
    void canMoveToWhenDeliveredOrCancelledShouldReturnFalse(OrderStatus last) {
        Order order = Order.place(open(milk(1)), PaymentMethod.CASH_ON_DELIVERY, NOW);
        if (last == OrderStatus.DELIVERED) {
            order.moveTo(OrderStatus.PICKING, LATER, StatusChangeSource.STORE, STAFF);
            order.moveTo(OrderStatus.PACKED, LATER, StatusChangeSource.STORE, STAFF);
            order.moveTo(OrderStatus.OUT_FOR_DELIVERY, LATER, StatusChangeSource.STORE, STAFF);
        }
        order.moveTo(last, LATER, StatusChangeSource.STORE, STAFF);

        for (OrderStatus next : OrderStatus.values()) {
            assertThat(order.canMoveTo(next)).as(next.name()).isFalse();
        }
    }
}