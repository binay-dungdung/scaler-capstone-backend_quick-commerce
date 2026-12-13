package com.binaydungdung.quickcommerce.ordering.dtos;

import com.binaydungdung.quickcommerce.ordering.api.OrderDetails;
import com.binaydungdung.quickcommerce.ordering.api.OrderItemDetails;
import com.binaydungdung.quickcommerce.ordering.api.OrderStatus;
import com.binaydungdung.quickcommerce.ordering.api.OrderStatusChange;
import com.binaydungdung.quickcommerce.ordering.api.PaymentMethod;
import com.binaydungdung.quickcommerce.ordering.api.StatusChangeSource;
import com.binaydungdung.quickcommerce.payment.api.GatewayName;
import com.binaydungdung.quickcommerce.payment.api.PaymentCheckout;
import com.binaydungdung.quickcommerce.payment.api.PaymentDetails;
import com.binaydungdung.quickcommerce.payment.api.PaymentStatus;
import com.binaydungdung.quickcommerce.payment.api.RefundDetails;
import com.binaydungdung.quickcommerce.payment.api.RefundStatus;
import com.binaydungdung.quickcommerce.shared.web.MoneyResponse;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

public record OrderResponse(
        @Schema(requiredMode = REQUIRED) UUID id,
        @Schema(requiredMode = REQUIRED) UUID storeId,
        @Schema(requiredMode = REQUIRED) OrderStatus status,
        @Schema(requiredMode = REQUIRED, description = "With the names and prices they had at checkout")
        List<Item> items,
        @Schema(requiredMode = REQUIRED) MoneyResponse total,
        @Schema(requiredMode = REQUIRED) PaymentMethod paymentMethod,
        @Schema(requiredMode = REQUIRED) AddressResponse deliveryAddress,
        @Schema(requiredMode = REQUIRED) Instant placedAt,
        @Schema(description = "When the order should reach the customer, set when the order is confirmed; null "
            + "while an online order waits for its payment")
        Instant promisedBy,
        @Schema(requiredMode = REQUIRED, description = "Every status the order had, oldest first")
        List<StatusChange> history,
        @Schema(description = "The online payment; null for cash on delivery") Payment payment
) {

    /**
     * gateway and gatewayOrderId are null while no gateway could be reached; then the app asks again with POST
     * /api/v1/orders/{orderId}/payment. checkout is shown to the customer only, and only while the payment can be paid.
     */
    public record Payment(
            @Schema(requiredMode = REQUIRED) PaymentStatus status,
            @Schema(requiredMode = REQUIRED) MoneyResponse amount,
            @Schema(example = "RAZORPAY") GatewayName gateway,
            @Schema(example = "order_IluGWxBm9U8zJ8") String gatewayOrderId,
            @Schema(requiredMode = REQUIRED, description = "The order is cancelled if it is not paid by then")
            Instant payBy,
            @Schema(requiredMode = REQUIRED, example = "0") int failedAttempts,
            @Schema(example = "Card declined by the bank") String lastFailureReason,
            Instant paidAt,
            @Schema(description = "The money going back to the customer; null while nothing is to go back")
            Refund refund,
            @Schema(description = """
                What the app opens the gateway's checkout screen with. Only in the customer's own answers, and null \
                once the payment is paid, ended or its time ran out.""")
            Checkout checkout
    ) {

        static Payment of(PaymentDetails payment, boolean withCheckout) {
            return payment == null ? null : new Payment(payment.status(), MoneyResponse.of(payment.amount()),
                    payment.gateway(), payment.gatewayOrderId(), payment.expiresAt(), payment.failedAttempts(),
                    payment.lastFailureReason(), payment.paidAt(), Refund.of(payment.refund()),
                    withCheckout ? Checkout.of(payment.checkout()) : null);
        }
    }

    /**
     * Razorpay's checkout takes key and orderId. Stripe's takes key and clientSecret, the PaymentIntent's client
     * secret, which only the paying customer may see. The simulated gateway has no key and no client secret.
     */
    public record Checkout(
            @Schema(requiredMode = REQUIRED, example = "RAZORPAY") GatewayName gateway,
            @Schema(requiredMode = REQUIRED, example = "order_IluGWxBm9U8zJ8") String orderId,
            @Schema(description = "Razorpay's key id or Stripe's publishable key", example = "rzp_test_1DP5mmOlF5G5ag")
            String key,
            @Schema(description = "Stripe only",
                example = "pi_3MtwBwLkdIwHu7ix28a3tqPa_secret_YrKJUKribcBjcG8HVhfZluoGH") String clientSecret
    ) {

        static Checkout of(PaymentCheckout checkout) {
            return checkout == null ? null : new Checkout(checkout.gateway(), checkout.gatewayOrderId(),
                    checkout.publicKey(), checkout.clientSecret());
        }

        /** The client secret is left out, so that it never reaches a log. */
        @Override
        public String toString() {
            return "Checkout[gateway=" + gateway + ", orderId=" + orderId + "]";
        }
    }

    /**
     * PENDING and PROCESSING both mean the money is on its way, which can take days at the customer's bank. FAILED
     * means it did not get there yet; support sends it again.
     */
    public record Refund(
            @Schema(requiredMode = REQUIRED) RefundStatus status,
            @Schema(requiredMode = REQUIRED) MoneyResponse amount,
            @Schema(requiredMode = REQUIRED) Instant requestedAt,
            Instant refundedAt
    ) {

        static Refund of(RefundDetails refund) {
            return refund == null ? null : new Refund(refund.status(), MoneyResponse.of(refund.amount()),
                    refund.createdAt(), refund.refundedAt());
        }
    }

    public record Item(
            @Schema(requiredMode = REQUIRED) UUID productId,
            @Schema(requiredMode = REQUIRED, example = "Amul Taaza Toned Milk") String name,
            @Schema(requiredMode = REQUIRED, example = "500 ml") String packSize,
            @Schema(requiredMode = REQUIRED, example = "2") int quantity,
            @Schema(requiredMode = REQUIRED) MoneyResponse price,
            @Schema(requiredMode = REQUIRED) MoneyResponse lineTotal
    ) {

        static Item of(OrderItemDetails item) {
            return new Item(item.productId().value(), item.name(), item.packSize(), item.quantity(),
                    MoneyResponse.of(item.price()), MoneyResponse.of(item.lineTotal()));
        }
    }

    /** The customer sees who made each change, but not which store staff account it was. */
    public record StatusChange(
            @Schema(requiredMode = REQUIRED) OrderStatus status,
            @Schema(requiredMode = REQUIRED) Instant changedAt,
            @Schema(description = "Who made the change; null for changes made before it was recorded")
            StatusChangeSource source,
            @Schema(description = "The account of the customer or store staff who made the change. Only in answers "
                + "to store operators and platform admins, and null for a payment's change")
            UUID changedBy
    ) {

        static StatusChange of(OrderStatusChange change, boolean withChangedBy) {
            return new StatusChange(change.status(), change.changedAt(), change.source(),
                    withChangedBy && change.changedBy() != null ? change.changedBy().value() : null);
        }
    }

    /** For store operators and platform admins: who changed the status, without the payment's checkout. */
    public static OrderResponse forStaff(OrderDetails order) {
        return of(order, false, true);
    }

    /** For the customer's list of orders: without the payment's checkout. */
    public static OrderResponse forCustomerList(OrderDetails order) {
        return of(order, false, false);
    }

    /** For the customer's answers about one order: with the payment's checkout while it can be paid. */
    public static OrderResponse forCustomer(OrderDetails order) {
        return of(order, true, false);
    }

    private static OrderResponse of(OrderDetails order, boolean withCheckout, boolean withChangedBy) {
        return new OrderResponse(order.id().value(), order.storeId().value(), order.status(),
                order.items().stream().map(Item::of).toList(), MoneyResponse.of(order.total()),
                order.paymentMethod(), AddressResponse.of(order.deliveryAddress()), order.placedAt(),
                order.promisedBy(),
                order.history().stream().map(change -> StatusChange.of(change, withChangedBy)).toList(),
                Payment.of(order.payment(), withCheckout));
    }
}