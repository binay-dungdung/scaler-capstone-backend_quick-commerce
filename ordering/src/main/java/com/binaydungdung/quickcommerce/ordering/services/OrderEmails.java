package com.binaydungdung.quickcommerce.ordering.services;

import com.binaydungdung.quickcommerce.identity.api.account.AccountEmailService;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.ordering.api.OrderDetails;
import com.binaydungdung.quickcommerce.ordering.api.OrderItemDetails;
import com.binaydungdung.quickcommerce.ordering.api.OrderStatus;
import com.binaydungdung.quickcommerce.ordering.api.OrderStatusChange;
import com.binaydungdung.quickcommerce.ordering.api.OrderStatusListener;
import com.binaydungdung.quickcommerce.ordering.api.PaymentMethod;
import com.binaydungdung.quickcommerce.ordering.api.StatusChangeSource;
import com.binaydungdung.quickcommerce.ordering.repositories.OrderRepository;
import com.binaydungdung.quickcommerce.payment.api.RefundDetails;
import com.binaydungdung.quickcommerce.payment.api.RefundListener;
import com.binaydungdung.quickcommerce.shared.domain.money.Money;
import com.binaydungdung.quickcommerce.storenetwork.api.DarkStoreDetails;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreNetworkService;
import org.springframework.stereotype.Component;

import java.text.NumberFormat;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Emails the customer when their order is confirmed, goes out for delivery, is delivered or is cancelled, and when the
 * money of a cancelled order is back with them. Each email is queued in the transaction of the change it is about, so
 * it goes out if and only if the change is saved, and a status the order already had sends nothing. An online order
 * waiting for its payment is not emailed about: its confirmation comes once it is paid. Times are in the store's time
 * zone, which is where the customer is.
 */
@Component
public class OrderEmails implements OrderStatusListener, RefundListener {

    private static final Locale INDIA = Locale.forLanguageTag("en-IN");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("h:mm a", Locale.ENGLISH);

    private final AccountEmailService emails;
    private final StoreNetworkService stores;
    private final OrderRepository orders;

    public OrderEmails(AccountEmailService emails, StoreNetworkService stores, OrderRepository orders) {
        this.emails = emails;
        this.stores = stores;
        this.orders = orders;
    }

    @Override
    public void orderStatusChanged(OrderDetails order) {
        OrderStatus status = order.status();
        if (status != OrderStatus.CONFIRMED && status != OrderStatus.OUT_FOR_DELIVERY
                && status != OrderStatus.DELIVERED && status != OrderStatus.CANCELLED) {
            return;
        }
        Store store = store(order.storeId());
        String subject = "Your order " + number(order.id().value()) + switch (status) {
            case CONFIRMED -> " is confirmed";
            case OUT_FOR_DELIVERY -> " is on its way";
            case DELIVERED -> " was delivered";
            default -> " was cancelled";
        };
        String body = switch (status) {
            case CONFIRMED -> confirmed(order, store);
            case OUT_FOR_DELIVERY -> onItsWay(order, store);
            case DELIVERED -> delivered(order, store);
            default -> cancelled(order, store);
        };
        email(order.id().value(), subject, body);
    }

    @Override
    public void refundReachedCustomer(RefundDetails refund) {
        Store store = orders.findStoreId(refund.orderId()).map(id -> store(new StoreId(id)))
                .orElse(Store.UNKNOWN);
        email(refund.orderId(), "Your refund for order " + number(refund.orderId()) + " is done", """
                The %s you paid for your order from %s is back where you paid it from. Your bank or card can take a \
                few days to show it.
                """.formatted(money(refund.amount()), store.name()));
    }

    private static String confirmed(OrderDetails order, Store store) {
        String items = order.items().stream().map(OrderEmails::line).collect(Collectors.joining("\n"));
        String promise = order.promisedBy() == null ? ""
                : " It should reach you by " + store.time(order.promisedBy()) + ".";
        String payment = order.paymentMethod() == PaymentMethod.CASH_ON_DELIVERY
                ? "You pay " + money(order.total()) + " in cash when it arrives."
                : "You paid " + money(order.total()) + " online.";
        return """
                %s has your order and is packing it.%s

                %s

                Total: %s. %s

                It goes to: %s
                """.formatted(store.name(), promise, items, money(order.total()), payment,
                order.deliveryAddress().text());
    }

    private static String onItsWay(OrderDetails order, Store store) {
        String cash = order.paymentMethod() == PaymentMethod.CASH_ON_DELIVERY
                ? " Please keep " + money(order.total()) + " in cash ready." : "";
        return """
                A rider has picked up your order from %s and is on the way to %s.%s You can follow the rider in the \
                app.
                """.formatted(store.name(), order.deliveryAddress().text(), cash);
    }

    private static String delivered(OrderDetails order, Store store) {
        return """
                Your order from %s was delivered at %s. Thank you for ordering with Quick Commerce.
                """.formatted(store.name(), store.time(last(order).changedAt()));
    }

    private static String cancelled(OrderDetails order, Store store) {
        String why = switch (last(order).source() == null ? StatusChangeSource.STORE : last(order).source()) {
            case CUSTOMER -> "You cancelled your order from " + store.name() + ".";
            case PAYMENT -> "Your order from " + store.name() + " was cancelled because it was not paid in time.";
            default -> store.name() + " had to cancel your order. We are sorry about that.";
        };
        boolean paid = order.paymentMethod() == PaymentMethod.ONLINE && order.history().stream()
                .anyMatch(change -> change.status() == OrderStatus.CONFIRMED);
        String refund = paid ? " The " + money(order.total()) + " you paid is on its way back to you, and we will "
                + "email you when it gets there." : "";
        return why + refund + "\n";
    }

    private void email(UUID orderId, String subject, String body) {
        orders.findAccountId(orderId)
                .ifPresent(accountId -> emails.emailAccount(new AccountId(accountId), subject, body));
    }

    private Store store(StoreId storeId) {
        return stores.findDarkStore(storeId).map(Store::of).orElse(Store.UNKNOWN);
    }

    private static OrderStatusChange last(OrderDetails order) {
        return order.history().get(order.history().size() - 1);
    }

    private static String line(OrderItemDetails item) {
        return "- %d x %s (%s): %s".formatted(item.quantity(), item.name(), item.packSize(), money(item.lineTotal()));
    }

    /** The first eight characters of the order id, short enough to read out to support. */
    static String number(UUID orderId) {
        return orderId.toString().substring(0, 8).toUpperCase(Locale.ROOT);
    }

    static String money(Money money) {
        NumberFormat format = NumberFormat.getCurrencyInstance(INDIA);
        format.setCurrency(money.currency());
        return format.format(money.amount());
    }

    private record Store(String name, ZoneId timeZone) {

        /** For a store that cannot be found, which only a bug can cause; the email still goes out. */
        static final Store UNKNOWN = new Store("Quick Commerce", ZoneOffset.UTC);

        static Store of(DarkStoreDetails store) {
            return new Store(store.name(), store.timeZone());
        }

        String time(Instant instant) {
            return TIME.format(instant.atZone(timeZone));
        }
    }
}
