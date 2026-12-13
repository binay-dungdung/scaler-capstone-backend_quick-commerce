package com.binaydungdung.quickcommerce.ordering.controllers;

import com.binaydungdung.quickcommerce.catalog.api.Paging;
import com.binaydungdung.quickcommerce.catalog.api.ProductId;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.ordering.api.CheckoutId;
import com.binaydungdung.quickcommerce.ordering.api.OrderChangeFailure;
import com.binaydungdung.quickcommerce.ordering.api.OrderDetails;
import com.binaydungdung.quickcommerce.ordering.api.OrderId;
import com.binaydungdung.quickcommerce.ordering.api.OrderItemDetails;
import com.binaydungdung.quickcommerce.ordering.api.OrderPage;
import com.binaydungdung.quickcommerce.ordering.api.OrderPaymentFailure;
import com.binaydungdung.quickcommerce.ordering.api.OrderService;
import com.binaydungdung.quickcommerce.ordering.api.OrderStatus;
import com.binaydungdung.quickcommerce.ordering.api.OrderStatusChange;
import com.binaydungdung.quickcommerce.ordering.api.PaymentMethod;
import com.binaydungdung.quickcommerce.ordering.api.PlaceOrderCommand;
import com.binaydungdung.quickcommerce.ordering.api.PlaceOrderFailure;
import com.binaydungdung.quickcommerce.ordering.api.PlacedOrder;
import com.binaydungdung.quickcommerce.ordering.api.StatusChangeSource;
import com.binaydungdung.quickcommerce.payment.api.GatewayName;
import com.binaydungdung.quickcommerce.payment.api.PaymentCheckout;
import com.binaydungdung.quickcommerce.payment.api.PaymentDetails;
import com.binaydungdung.quickcommerce.payment.api.PaymentId;
import com.binaydungdung.quickcommerce.payment.api.PaymentStatus;
import com.binaydungdung.quickcommerce.payment.api.RefundDetails;
import com.binaydungdung.quickcommerce.payment.api.RefundId;
import com.binaydungdung.quickcommerce.payment.api.RefundReason;
import com.binaydungdung.quickcommerce.payment.api.RefundStatus;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreOperatorService;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreStaff;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.security.Principal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.binaydungdung.quickcommerce.ordering.TestOrdering.HOME;
import static com.binaydungdung.quickcommerce.ordering.TestOrdering.rupees;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Security filters are off here; the caller is the principal set on each request, as the access token would set it.
 * The store side is called by a store operator who runs {@link #STORE} unless a test says otherwise.
 */
@WebMvcTest({OrderController.class, AdminOrderController.class})
@AutoConfigureMockMvc(addFilters = false)
class OrderControllerTest {

    private static final AccountId BINAY = new AccountId(UUID.fromString("0f0e5a7c-3b1d-4c55-9d1e-2a6b8c4d7e01"));
    private static final StoreId STORE = new StoreId(UUID.fromString("8a0f6f43-4b8e-4f0e-9a52-3f1d0c6d2b11"));
    private static final ProductId MILK = new ProductId(UUID.fromString("6b7e0c55-1f3a-4f7e-8d2b-6c0a9e4d1a01"));
    private static final CheckoutId CHECKOUT = new CheckoutId(UUID.fromString("3c1d2e4f-5a6b-4c7d-8e9f-0a1b2c3d4e5f"));
    private static final Principal CALLER = BINAY.value()::toString;
    private static final AccountId OPERATOR = new AccountId(UUID.fromString("2b7d4e1f-9c3a-4d6b-8e5f-1a2b3c4d5e6f"));
    private static final Principal STORE_CALLER = OPERATOR.value()::toString;
    private static final Instant PLACED_AT = Instant.parse("2026-12-05T04:32:00Z");
    private static final OrderDetails ORDER = new OrderDetails(
            new OrderId(UUID.fromString("9d8c7b6a-5f4e-4d3c-8b2a-1f0e9d8c7b6a")), STORE, OrderStatus.CONFIRMED,
            List.of(new OrderItemDetails(MILK, "Toned Milk", "500 ml", 2, rupees("27"), rupees("54"))),
            rupees("54"), PaymentMethod.CASH_ON_DELIVERY, HOME, PLACED_AT, PLACED_AT.plusSeconds(840),
            List.of(new OrderStatusChange(OrderStatus.CONFIRMED, PLACED_AT, StatusChangeSource.CUSTOMER, BINAY)), null);
    private static final OrderId ONLINE_ID = new OrderId(UUID.fromString("5e4d3c2b-1a0f-4e9d-8c7b-6a5f4e3d2c1b"));
    private static final PaymentDetails PAYMENT = new PaymentDetails(
            new PaymentId(UUID.fromString("7a6b5c4d-3e2f-4a1b-9c8d-7e6f5a4b3c2d")), ONLINE_ID.value(), BINAY,
            rupees("54"), PaymentStatus.PENDING, GatewayName.RAZORPAY, "order_IluGWxBm9U8zJ8", null, 1,
            "Card declined by the bank", PLACED_AT, PLACED_AT.plusSeconds(600), null, null,
            new PaymentCheckout(GatewayName.RAZORPAY, "order_IluGWxBm9U8zJ8", "rzp_test_1DP5mmOlF5G5ag", null));
    private static final OrderDetails ONLINE_ORDER = new OrderDetails(ONLINE_ID, STORE, OrderStatus.PAYMENT_PENDING,
            ORDER.items(), rupees("54"), PaymentMethod.ONLINE, HOME, PLACED_AT, null,
            List.of(new OrderStatusChange(OrderStatus.PAYMENT_PENDING, PLACED_AT, StatusChangeSource.CUSTOMER, BINAY)),
            PAYMENT);

    @Autowired
    private MockMvc mockMvc;
    @MockitoBean
    private OrderService orderService;
    @MockitoBean
    private StoreOperatorService storeOperators;

    @BeforeEach
    void theOperatorRunsTheStore() {
        when(storeOperators.runsStore(new StoreStaff(OPERATOR, false), STORE)).thenReturn(true);
        when(orderService.findOrderStore(ORDER.id())).thenReturn(Optional.of(STORE));
    }

    @Test
    void aNewOrderAnswers201WithItsAddressAndTheSameCheckoutAgainAnswers200() throws Exception {
        when(orderService.placeOrder(any()))
                .thenReturn(Result.success(new PlacedOrder(ORDER, true)))
                .thenReturn(Result.success(new PlacedOrder(ORDER, false)));
        String id = ORDER.id().value().toString();

        mockMvc.perform(placeOrder())
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.LOCATION, "/api/v1/orders/" + id))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.id").value(id))
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.items[0].productId").value(MILK.value().toString()))
                .andExpect(jsonPath("$.items[0].lineTotal.amount").value(54.00))
                .andExpect(jsonPath("$.total.amount").value(54.00))
                .andExpect(jsonPath("$.paymentMethod").value("CASH_ON_DELIVERY"))
                .andExpect(jsonPath("$.deliveryAddress.address").value(HOME.text()))
                .andExpect(jsonPath("$.placedAt").value("2026-12-05T04:32:00Z"))
                .andExpect(jsonPath("$.promisedBy").value("2026-12-05T04:46:00Z"))
                .andExpect(jsonPath("$.history[0].status").value("CONFIRMED"))
                .andExpect(jsonPath("$.payment").doesNotExist());
        mockMvc.perform(placeOrder())
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION))
                .andExpect(jsonPath("$.id").value(id));
        verify(orderService, times(2))
                .placeOrder(new PlaceOrderCommand(BINAY, CHECKOUT, PaymentMethod.CASH_ON_DELIVERY));
    }

    @Test
    void anOnlineOrderComesWithWhatTheAppNeedsToOpenTheGatewaysCheckoutScreen() throws Exception {
        when(orderService.placeOrder(any())).thenReturn(Result.success(new PlacedOrder(ONLINE_ORDER, true)));

        mockMvc.perform(post("/api/v1/orders").principal(CALLER)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"checkoutId": "%s", "paymentMethod": "ONLINE"}""".formatted(CHECKOUT.value())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PAYMENT_PENDING"))
                .andExpect(jsonPath("$.paymentMethod").value("ONLINE"))
                .andExpect(jsonPath("$.payment.status").value("PENDING"))
                .andExpect(jsonPath("$.payment.amount.amount").value(54.00))
                .andExpect(jsonPath("$.payment.gateway").value("RAZORPAY"))
                .andExpect(jsonPath("$.payment.gatewayOrderId").value("order_IluGWxBm9U8zJ8"))
                .andExpect(jsonPath("$.payment.payBy").value("2026-12-05T04:42:00Z"))
                .andExpect(jsonPath("$.payment.failedAttempts").value(1))
                .andExpect(jsonPath("$.payment.lastFailureReason").value("Card declined by the bank"))
                .andExpect(jsonPath("$.payment.checkout.gateway").value("RAZORPAY"))
                .andExpect(jsonPath("$.payment.checkout.orderId").value("order_IluGWxBm9U8zJ8"))
                .andExpect(jsonPath("$.payment.checkout.key").value("rzp_test_1DP5mmOlF5G5ag"))
                .andExpect(jsonPath("$.payment.checkout.clientSecret").doesNotExist())
                .andExpect(jsonPath("$.payment.id").doesNotExist())
                .andExpect(jsonPath("$.payment.accountId").doesNotExist())
                .andExpect(jsonPath("$.payment.refund").doesNotExist());
        verify(orderService).placeOrder(new PlaceOrderCommand(BINAY, CHECKOUT, PaymentMethod.ONLINE));
    }

    @Test
    void aStripePaymentGivesTheCustomerItsPublishableKeyAndClientSecretButNeverTheStore() throws Exception {
        String clientSecret = "pi_3MtwBwLkdIwHu7ix28a3tqPa_secret_YrKJUKribcBjcG8HVhfZluoGH";
        PaymentDetails atStripe = new PaymentDetails(PAYMENT.id(), ONLINE_ID.value(), BINAY, rupees("54"),
                PaymentStatus.PENDING, GatewayName.STRIPE, "pi_3MtwBwLkdIwHu7ix28a3tqPa", null, 0, null, PLACED_AT,
                PLACED_AT.plusSeconds(600), null, null, new PaymentCheckout(GatewayName.STRIPE,
                "pi_3MtwBwLkdIwHu7ix28a3tqPa", "pk_test_TYooMQauvdEDq54NiTphI7jx", clientSecret));
        OrderDetails order = new OrderDetails(ONLINE_ID, STORE, OrderStatus.PAYMENT_PENDING, ORDER.items(),
                rupees("54"), PaymentMethod.ONLINE, HOME, PLACED_AT, null,
                ONLINE_ORDER.history(), atStripe);
        when(orderService.findOrder(BINAY, ONLINE_ID)).thenReturn(Optional.of(order));
        when(orderService.startPayment(BINAY, ONLINE_ID)).thenReturn(Result.success(order));
        when(orderService.listOrders(BINAY, new Paging(0, 20))).thenReturn(new OrderPage(List.of(order), 0, 20,
                false));
        when(orderService.listStoreOrders(STORE, OrderStatus.PAYMENT_PENDING, new Paging(0, 20)))
                .thenReturn(new OrderPage(List.of(order), 0, 20, false));

        mockMvc.perform(get("/api/v1/orders/{orderId}", ONLINE_ID.value()).principal(CALLER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.payment.gateway").value("STRIPE"))
                .andExpect(jsonPath("$.payment.checkout.gateway").value("STRIPE"))
                .andExpect(jsonPath("$.payment.checkout.orderId").value("pi_3MtwBwLkdIwHu7ix28a3tqPa"))
                .andExpect(jsonPath("$.payment.checkout.key").value("pk_test_TYooMQauvdEDq54NiTphI7jx"))
                .andExpect(jsonPath("$.payment.checkout.clientSecret").value(clientSecret));
        mockMvc.perform(startPayment()).andExpect(status().isOk())
                .andExpect(jsonPath("$.payment.checkout.clientSecret").value(clientSecret));
        mockMvc.perform(get("/api/v1/orders").principal(CALLER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orders[0].payment.gatewayOrderId").value("pi_3MtwBwLkdIwHu7ix28a3tqPa"))
                .andExpect(jsonPath("$.orders[0].payment.checkout").doesNotExist());
        mockMvc.perform(get("/api/v1/admin/orders").principal(STORE_CALLER).param("storeId", STORE.value().toString())
                        .param("status", "PAYMENT_PENDING"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orders[0].payment.gateway").value("STRIPE"))
                .andExpect(jsonPath("$.orders[0].payment.checkout").doesNotExist());
    }

    @Test
    void aCancelledPaidOrderShowsItsRefundWithoutTheGatewaysDetails() throws Exception {
        Instant cancelledAt = PLACED_AT.plusSeconds(300);
        RefundDetails refund = new RefundDetails(new RefundId(UUID.fromString("1b2c3d4e-5f6a-4b7c-8d9e-0f1a2b3c4d5e")),
                PAYMENT.id(), ONLINE_ID.value(), rupees("54"), RefundReason.ORDER_CANCELLED, RefundStatus.PROCESSING,
                GatewayName.RAZORPAY, "rfnd_FP8QHiV938haTz", 1, 1, null, null, cancelledAt, null, null);
        PaymentDetails paid = new PaymentDetails(PAYMENT.id(), ONLINE_ID.value(), BINAY, rupees("54"),
                PaymentStatus.PAID, GatewayName.RAZORPAY, "order_IluGWxBm9U8zJ8", "pay_29QQoUBi66xm2f", 1,
                "Card declined by the bank", PLACED_AT, PLACED_AT.plusSeconds(600), PLACED_AT.plusSeconds(60), refund,
                null);
        OrderDetails cancelled = new OrderDetails(ONLINE_ID, STORE, OrderStatus.CANCELLED, ORDER.items(),
                rupees("54"), PaymentMethod.ONLINE, HOME, PLACED_AT, PLACED_AT.plusSeconds(900),
                List.of(ONLINE_ORDER.history().get(0),
                        new OrderStatusChange(OrderStatus.CONFIRMED, PLACED_AT.plusSeconds(60),
                                StatusChangeSource.PAYMENT, null),
                        new OrderStatusChange(OrderStatus.CANCELLED, cancelledAt, StatusChangeSource.CUSTOMER, BINAY)),
                paid);
        when(orderService.cancelOrder(BINAY, ONLINE_ID)).thenReturn(Result.success(cancelled));

        mockMvc.perform(post("/api/v1/orders/{orderId}/cancel", ONLINE_ID.value()).principal(CALLER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.payment.status").value("PAID"))
                .andExpect(jsonPath("$.payment.refund.status").value("PROCESSING"))
                .andExpect(jsonPath("$.payment.refund.amount.amount").value(54.00))
                .andExpect(jsonPath("$.payment.refund.requestedAt").value("2026-12-05T04:37:00Z"))
                .andExpect(jsonPath("$.payment.refund.refundedAt").doesNotExist())
                .andExpect(jsonPath("$.payment.refund.gatewayRefundId").doesNotExist())
                .andExpect(jsonPath("$.payment.refund.id").doesNotExist())
                .andExpect(jsonPath("$.payment.checkout").doesNotExist());
    }

    @Test
    void startingAnOrdersPaymentAnswersWithTheOrderOrSaysWhyItCannot() throws Exception {
        when(orderService.startPayment(BINAY, ONLINE_ID))
                .thenReturn(Result.success(ONLINE_ORDER))
                .thenReturn(Result.failure(new OrderPaymentFailure.OrderNotFound(ONLINE_ID)))
                .thenReturn(Result.failure(new OrderPaymentFailure.NotAwaitingPayment(ONLINE_ID,
                        OrderStatus.CONFIRMED)))
                .thenReturn(Result.failure(new OrderPaymentFailure.PaymentTimeRanOut(ONLINE_ID)))
                .thenReturn(Result.failure(new OrderPaymentFailure.GatewayUnavailable(ONLINE_ID)));

        mockMvc.perform(startPayment()).andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.payment.gatewayOrderId").value("order_IluGWxBm9U8zJ8"));
        mockMvc.perform(startPayment()).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ORDER_NOT_FOUND"));
        mockMvc.perform(startPayment()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ORDER_NOT_AWAITING_PAYMENT"))
                .andExpect(jsonPath("$.status").value("CONFIRMED"));
        mockMvc.perform(startPayment()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PAYMENT_TIME_RAN_OUT"));
        mockMvc.perform(startPayment()).andExpect(status().isServiceUnavailable())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "5"))
                .andExpect(jsonPath("$.code").value("PAYMENT_GATEWAY_UNAVAILABLE"));
    }

    @Test
    void aCheckoutThatCannotBeOrderedSaysWhy() throws Exception {
        when(orderService.placeOrder(any()))
                .thenReturn(Result.failure(new PlaceOrderFailure.CheckoutNotFound(CHECKOUT)))
                .thenReturn(Result.failure(new PlaceOrderFailure.CheckoutExpired(CHECKOUT)))
                .thenReturn(Result.failure(new PlaceOrderFailure.CheckoutReplaced(CHECKOUT)));

        mockMvc.perform(placeOrder()).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CHECKOUT_NOT_FOUND"));
        mockMvc.perform(placeOrder()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CHECKOUT_EXPIRED"));
        mockMvc.perform(placeOrder()).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CHECKOUT_REPLACED"));
    }

    @Test
    void aCustomerReadsTheirOrdersAndAMissingOneIs404() throws Exception {
        when(orderService.listOrders(BINAY, new Paging(1, 5))).thenReturn(new OrderPage(List.of(ORDER), 1, 5, true));
        when(orderService.findOrder(eq(BINAY), any())).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/v1/orders").principal(CALLER).param("page", "1").param("size", "5"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.orders[0].id").value(ORDER.id().value().toString()))
                .andExpect(jsonPath("$.page").value(1))
                .andExpect(jsonPath("$.size").value(5))
                .andExpect(jsonPath("$.hasMore").value(true));
        mockMvc.perform(get("/api/v1/orders/{orderId}", UUID.randomUUID()).principal(CALLER))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ORDER_NOT_FOUND"));
    }

    @Test
    void cancellingAfterPickingStartedIsAConflictWithTheOrdersStatus() throws Exception {
        when(orderService.cancelOrder(BINAY, ORDER.id())).thenReturn(Result.failure(
                new OrderChangeFailure.NotAllowed(ORDER.id(), OrderStatus.PICKING, OrderStatus.CANCELLED)));

        mockMvc.perform(post("/api/v1/orders/{orderId}/cancel", ORDER.id().value()).principal(CALLER))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STATUS_CHANGE_NOT_ALLOWED"))
                .andExpect(jsonPath("$.status").value("PICKING"));
    }

    @Test
    void aStoreListsItsOrdersByStatusAndMovesThem() throws Exception {
        when(orderService.listStoreOrders(STORE, OrderStatus.CONFIRMED, new Paging(0, 20)))
                .thenReturn(new OrderPage(List.of(ORDER), 0, 20, false));
        when(orderService.changeStatus(ORDER.id(), OrderStatus.PICKING, OPERATOR)).thenReturn(Result.success(ORDER));
        when(orderService.changeStatus(ORDER.id(), OrderStatus.DELIVERED, OPERATOR)).thenReturn(Result.failure(
                new OrderChangeFailure.NotAllowed(ORDER.id(), OrderStatus.CONFIRMED, OrderStatus.DELIVERED)));

        mockMvc.perform(get("/api/v1/admin/orders").principal(STORE_CALLER).param("storeId", STORE.value().toString())
                        .param("status", "CONFIRMED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orders[0].id").value(ORDER.id().value().toString()))
                .andExpect(jsonPath("$.hasMore").value(false));
        mockMvc.perform(changeStatus("PICKING")).andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(ORDER.id().value().toString()));
        mockMvc.perform(changeStatus("DELIVERED")).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STATUS_CHANGE_NOT_ALLOWED"))
                .andExpect(jsonPath("$.status").value("CONFIRMED"));
    }

    @Test
    void theStoreSeesWhichAccountChangedTheStatusAndTheCustomerOnlyWhoChangedIt() throws Exception {
        Instant pickedAt = PLACED_AT.plusSeconds(120);
        OrderDetails picking = new OrderDetails(ORDER.id(), STORE, OrderStatus.PICKING, ORDER.items(), rupees("54"),
                PaymentMethod.CASH_ON_DELIVERY, HOME, PLACED_AT, ORDER.promisedBy(),
                List.of(ORDER.history().get(0),
                        new OrderStatusChange(OrderStatus.PICKING, pickedAt, StatusChangeSource.STORE, OPERATOR)),
                null);
        when(orderService.findOrder(BINAY, ORDER.id())).thenReturn(Optional.of(picking));
        when(orderService.listOrders(BINAY, new Paging(0, 20))).thenReturn(new OrderPage(List.of(picking), 0, 20,
                false));
        when(orderService.listStoreOrders(STORE, OrderStatus.PICKING, new Paging(0, 20)))
                .thenReturn(new OrderPage(List.of(picking), 0, 20, false));
        when(orderService.changeStatus(ORDER.id(), OrderStatus.PICKING, OPERATOR)).thenReturn(Result.success(picking));

        mockMvc.perform(get("/api/v1/orders/{orderId}", ORDER.id().value()).principal(CALLER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.history[0].source").value("CUSTOMER"))
                .andExpect(jsonPath("$.history[0].changedBy").doesNotExist())
                .andExpect(jsonPath("$.history[1].status").value("PICKING"))
                .andExpect(jsonPath("$.history[1].changedAt").value("2026-12-05T04:34:00Z"))
                .andExpect(jsonPath("$.history[1].source").value("STORE"))
                .andExpect(jsonPath("$.history[1].changedBy").doesNotExist());
        mockMvc.perform(get("/api/v1/orders").principal(CALLER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orders[0].history[1].source").value("STORE"))
                .andExpect(jsonPath("$.orders[0].history[1].changedBy").doesNotExist());
        mockMvc.perform(get("/api/v1/admin/orders").principal(STORE_CALLER).param("storeId", STORE.value().toString())
                        .param("status", "PICKING"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orders[0].history[0].changedBy").value(BINAY.value().toString()))
                .andExpect(jsonPath("$.orders[0].history[1].source").value("STORE"))
                .andExpect(jsonPath("$.orders[0].history[1].changedBy").value(OPERATOR.value().toString()));
        mockMvc.perform(changeStatus("PICKING"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.history[1].changedBy").value(OPERATOR.value().toString()));
    }

    @Test
    void anOperatorWhoDoesNotRunTheStoreCannotSeeOrMoveItsOrders() throws Exception {
        when(storeOperators.runsStore(new StoreStaff(OPERATOR, false), STORE)).thenReturn(false);

        mockMvc.perform(get("/api/v1/admin/orders").principal(STORE_CALLER).param("storeId", STORE.value().toString())
                        .param("status", "CONFIRMED"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("STORE_NOT_RUN_BY_CALLER"));
        mockMvc.perform(changeStatus("PICKING"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ORDER_NOT_FOUND"));

        verify(orderService, never()).listStoreOrders(any(), any(), any());
        verify(orderService, never()).changeStatus(any(), any(), any());
    }

    @Test
    void movingAnOrderThatDoesNotExistIs404() throws Exception {
        when(orderService.findOrderStore(ORDER.id())).thenReturn(Optional.empty());

        mockMvc.perform(changeStatus("PICKING"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ORDER_NOT_FOUND"));

        verify(orderService, never()).changeStatus(any(), any(), any());
    }

    private static MockHttpServletRequestBuilder placeOrder() {
        return post("/api/v1/orders").principal(CALLER)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"checkoutId": "%s", "paymentMethod": "CASH_ON_DELIVERY"}""".formatted(CHECKOUT.value()));
    }

    private static MockHttpServletRequestBuilder startPayment() {
        return post("/api/v1/orders/{orderId}/payment", ONLINE_ID.value()).principal(CALLER);
    }

    private static MockHttpServletRequestBuilder changeStatus(String status) {
        return post("/api/v1/admin/orders/{orderId}/status", ORDER.id().value()).principal(STORE_CALLER)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"status": "%s"}""".formatted(status));
    }
}