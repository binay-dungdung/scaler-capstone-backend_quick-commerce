package com.binaydungdung.quickcommerce.ordering.services;

import com.binaydungdung.quickcommerce.identity.api.account.AccountEmailService;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.ordering.api.OrderDetails;
import com.binaydungdung.quickcommerce.ordering.api.OrderId;
import com.binaydungdung.quickcommerce.ordering.api.OrderItemDetails;
import com.binaydungdung.quickcommerce.ordering.api.OrderStatus;
import com.binaydungdung.quickcommerce.ordering.api.OrderStatusChange;
import com.binaydungdung.quickcommerce.ordering.api.OrderStatusChanged;
import com.binaydungdung.quickcommerce.ordering.api.PaymentMethod;
import com.binaydungdung.quickcommerce.ordering.api.StatusChangeSource;
import com.binaydungdung.quickcommerce.ordering.repositories.OrderRepository;
import com.binaydungdung.quickcommerce.payment.api.GatewayName;
import com.binaydungdung.quickcommerce.payment.api.PaymentId;
import com.binaydungdung.quickcommerce.payment.api.RefundCompleted;
import com.binaydungdung.quickcommerce.payment.api.RefundDetails;
import com.binaydungdung.quickcommerce.payment.api.RefundId;
import com.binaydungdung.quickcommerce.payment.api.RefundReason;
import com.binaydungdung.quickcommerce.payment.api.RefundStatus;
import com.binaydungdung.quickcommerce.shared.domain.geo.GeoPoint;
import com.binaydungdung.quickcommerce.storenetwork.api.DarkStoreDetails;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreNetworkService;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.binaydungdung.quickcommerce.ordering.TestOrdering.HOME;
import static com.binaydungdung.quickcommerce.ordering.TestOrdering.NOW;
import static com.binaydungdung.quickcommerce.ordering.TestOrdering.newProductId;
import static com.binaydungdung.quickcommerce.ordering.TestOrdering.rupees;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The text of each email, made from the events alone. Times are in the store's zone: 04:30 UTC is 10:00 AM in
 * Bengaluru.
 */
class OrderEmailsTest {

    private static final OrderId ORDER = new OrderId(UUID.fromString("9d8c7b6a-5f4e-4d3c-8b2a-1f0e9d8c7b6a"));
    private static final StoreId STORE = new StoreId(UUID.fromString("8a0f6f43-4b8e-4f0e-9a52-3f1d0c6d2b11"));
    private static final AccountId BINAY = new AccountId(UUID.fromString("0f3c9a52-7d1e-4b6a-8c2f-5e9d1a7b3c40"));
    private static final AccountId STAFF = new AccountId(UUID.fromString("4c2f8d61-0b6e-4a8e-9a57-2f0d3c8b1e01"));

    private final AccountEmailService emails = mock(AccountEmailService.class);
    private final StoreNetworkService stores = mock(StoreNetworkService.class);
    private final OrderRepository orders = mock(OrderRepository.class);
    private final OrderEmails orderEmails = new OrderEmails(emails, stores, orders);
    private final List<String> sent = new ArrayList<>();

    @BeforeEach
    void setUp() {
        when(stores.findDarkStore(STORE)).thenReturn(Optional.of(new DarkStoreDetails(STORE, "Koramangala",
                "80 Feet Road", new GeoPoint(12.9352, 77.6245), 3000, ZoneId.of("Asia/Kolkata"), StoreStatus.ACTIVE,
                List.of(), NOW)));
        when(orders.findAccountId(ORDER.value())).thenReturn(Optional.of(BINAY.value()));
        when(orders.findStoreId(ORDER.value())).thenReturn(Optional.of(STORE.value()));
        when(emails.emailAccount(any(), anyString(), anyString())).thenAnswer(call -> {
            assertThat((AccountId) call.getArgument(0)).isEqualTo(BINAY);
            sent.add(call.getArgument(1) + "\n" + call.getArgument(2));
            return true;
        });
    }

    @Test
    void orderStatusChangedWhenConfirmedShouldEmailItemsArrivalTimeAndAmountToPay() {
        orderEmails.orderStatusChanged(order(PaymentMethod.CASH_ON_DELIVERY,
                change(OrderStatus.CONFIRMED, NOW, StatusChangeSource.CUSTOMER, BINAY)));

        assertThat(sent).containsExactly("""
                Your order 9D8C7B6A is confirmed
                Koramangala has your order and is packing it. It should reach you by 10:14 AM.

                - 2 x Toned Milk (500 ml): ₹56.00
                - 1 x Brown Bread (400 g): ₹45.00

                Total: ₹101.00. You pay ₹101.00 in cash when it arrives.

                It goes to: Flat 4B, 12th Main, Indiranagar, Bengaluru
                """);
    }

    @Test
    void orderStatusChangedWhenPaidOnlineShouldSayItWasPaid() {
        orderEmails.orderStatusChanged(order(PaymentMethod.ONLINE,
                change(OrderStatus.PAYMENT_PENDING, NOW, StatusChangeSource.CUSTOMER, BINAY),
                change(OrderStatus.CONFIRMED, NOW.plusSeconds(60), StatusChangeSource.PAYMENT, null)));

        assertThat(sent).singleElement().asString().contains("Total: ₹101.00. You paid ₹101.00 online.");
    }

    @Test
    void orderStatusChangedWhenOutForDeliveryOrDeliveredShouldEmail() {
        OrderStatusChange confirmed = change(OrderStatus.CONFIRMED, NOW, StatusChangeSource.CUSTOMER, BINAY);
        AccountId rider = AccountId.newId();
        OrderStatusChange pickedUp = change(OrderStatus.OUT_FOR_DELIVERY, NOW.plus(Duration.ofMinutes(6)),
                StatusChangeSource.RIDER, rider);

        orderEmails.orderStatusChanged(order(PaymentMethod.CASH_ON_DELIVERY, confirmed, pickedUp));
        orderEmails.orderStatusChanged(order(PaymentMethod.ONLINE, confirmed, pickedUp));
        orderEmails.orderStatusChanged(order(PaymentMethod.CASH_ON_DELIVERY, confirmed, pickedUp,
                change(OrderStatus.DELIVERED, NOW.plus(Duration.ofMinutes(12)), StatusChangeSource.RIDER, rider)));

        assertThat(sent).containsExactly("""
                Your order 9D8C7B6A is on its way
                A rider has picked up your order from Koramangala and is on the way to Flat 4B, 12th Main, \
                Indiranagar, Bengaluru. Please keep ₹101.00 in cash ready. You can follow the rider in the app.
                """, """
                Your order 9D8C7B6A is on its way
                A rider has picked up your order from Koramangala and is on the way to Flat 4B, 12th Main, \
                Indiranagar, Bengaluru. You can follow the rider in the app.
                """, """
                Your order 9D8C7B6A was delivered
                Your order from Koramangala was delivered at 10:12 AM. Thank you for ordering with Quick Commerce.
                """);
    }

    @Test
    void orderStatusChangedWhenCancelledShouldSayWhoAndWhetherMoneyGoesBack() {
        OrderStatusChange placed = change(OrderStatus.PAYMENT_PENDING, NOW, StatusChangeSource.CUSTOMER, BINAY);
        OrderStatusChange paid = change(OrderStatus.CONFIRMED, NOW, StatusChangeSource.PAYMENT, null);

        orderEmails.orderStatusChanged(order(PaymentMethod.CASH_ON_DELIVERY,
                change(OrderStatus.CONFIRMED, NOW, StatusChangeSource.CUSTOMER, BINAY),
                change(OrderStatus.CANCELLED, NOW, StatusChangeSource.CUSTOMER, BINAY)));
        orderEmails.orderStatusChanged(order(PaymentMethod.ONLINE, placed,
                change(OrderStatus.CANCELLED, NOW, StatusChangeSource.PAYMENT, null)));
        orderEmails.orderStatusChanged(order(PaymentMethod.ONLINE, placed, paid,
                change(OrderStatus.CANCELLED, NOW, StatusChangeSource.STORE, STAFF)));

        assertThat(sent).containsExactly("""
                Your order 9D8C7B6A was cancelled
                You cancelled your order from Koramangala.
                """, """
                Your order 9D8C7B6A was cancelled
                Your order from Koramangala was cancelled because it was not paid in time.
                """, """
                Your order 9D8C7B6A was cancelled
                Koramangala had to cancel your order. We are sorry about that. The ₹101.00 you paid is on its way \
                back to you, and we will email you when it gets there.
                """);
    }

    @Test
    void orderStatusChangedWhenStatusIsInternalShouldSendNothing() {
        OrderStatusChange confirmed = change(OrderStatus.CONFIRMED, NOW, StatusChangeSource.CUSTOMER, BINAY);

        orderEmails.orderStatusChanged(order(PaymentMethod.ONLINE,
                change(OrderStatus.PAYMENT_PENDING, NOW, StatusChangeSource.CUSTOMER, BINAY)));
        orderEmails.orderStatusChanged(order(PaymentMethod.CASH_ON_DELIVERY, confirmed,
                change(OrderStatus.PICKING, NOW, StatusChangeSource.STORE, STAFF)));
        orderEmails.orderStatusChanged(order(PaymentMethod.CASH_ON_DELIVERY, confirmed,
                change(OrderStatus.PACKED, NOW, StatusChangeSource.STORE, STAFF)));

        verify(emails, never()).emailAccount(any(), anyString(), anyString());
    }

    @Test
    void refundCompletedShouldEmail() {
        orderEmails.refundCompleted(RefundCompleted.of(new RefundDetails(new RefundId(UUID.randomUUID()),
                new PaymentId(UUID.randomUUID()), ORDER.value(), rupees("101.00"), RefundReason.ORDER_CANCELLED,
                RefundStatus.REFUNDED, GatewayName.RAZORPAY, "rfnd_1", 1, 1, null, null, NOW, NOW, null)));

        assertThat(sent).containsExactly("""
                Your refund for order 9D8C7B6A is done
                The ₹101.00 you paid for your order from Koramangala is back where you paid it from. Your bank or \
                card can take a few days to show it.
                """);
    }

    /** The event published when the order reached the last status of its history. */
    private static OrderStatusChanged order(PaymentMethod paymentMethod, OrderStatusChange... history) {
        OrderStatus status = history[history.length - 1].status();
        Instant promisedBy = status == OrderStatus.PAYMENT_PENDING ? null : NOW.plus(Duration.ofMinutes(14));
        return OrderStatusChanged.of(new OrderDetails(ORDER, STORE, status,
                List.of(new OrderItemDetails(newProductId(), "Toned Milk", "500 ml", 2, rupees("28"), rupees("56")),
                        new OrderItemDetails(newProductId(), "Brown Bread", "400 g", 1, rupees("45"),
                                rupees("45"))),
                rupees("101.00"), paymentMethod, HOME, NOW, promisedBy, List.of(history), null), BINAY.value());
    }

    private static OrderStatusChange change(OrderStatus status, Instant at, StatusChangeSource source,
                                            AccountId by) {
        return new OrderStatusChange(status, at, source, by);
    }
}
