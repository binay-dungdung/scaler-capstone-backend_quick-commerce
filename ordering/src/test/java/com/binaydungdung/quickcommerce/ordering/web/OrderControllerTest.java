package com.binaydungdung.quickcommerce.ordering.web;

import com.binaydungdung.quickcommerce.catalog.api.Paging;
import com.binaydungdung.quickcommerce.catalog.api.ProductId;
import com.binaydungdung.quickcommerce.identity.api.AccountId;
import com.binaydungdung.quickcommerce.ordering.api.CheckoutId;
import com.binaydungdung.quickcommerce.ordering.api.OrderChangeFailure;
import com.binaydungdung.quickcommerce.ordering.api.OrderDetails;
import com.binaydungdung.quickcommerce.ordering.api.OrderId;
import com.binaydungdung.quickcommerce.ordering.api.OrderItemDetails;
import com.binaydungdung.quickcommerce.ordering.api.OrderPage;
import com.binaydungdung.quickcommerce.ordering.api.OrderService;
import com.binaydungdung.quickcommerce.ordering.api.OrderStatus;
import com.binaydungdung.quickcommerce.ordering.api.OrderStatusChange;
import com.binaydungdung.quickcommerce.ordering.api.PaymentMethod;
import com.binaydungdung.quickcommerce.ordering.api.PlaceOrderCommand;
import com.binaydungdung.quickcommerce.ordering.api.PlaceOrderFailure;
import com.binaydungdung.quickcommerce.ordering.api.PlacedOrder;
import com.binaydungdung.quickcommerce.shareddomain.outcome.Result;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;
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
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Security filters are off here; the caller is the principal set on each request, as the access token would set it. */
@WebMvcTest({OrderController.class, AdminOrderController.class})
@AutoConfigureMockMvc(addFilters = false)
class OrderControllerTest {

    private static final AccountId BINAY = new AccountId(UUID.fromString("0f0e5a7c-3b1d-4c55-9d1e-2a6b8c4d7e01"));
    private static final StoreId STORE = new StoreId(UUID.fromString("8a0f6f43-4b8e-4f0e-9a52-3f1d0c6d2b11"));
    private static final ProductId MILK = new ProductId(UUID.fromString("6b7e0c55-1f3a-4f7e-8d2b-6c0a9e4d1a01"));
    private static final CheckoutId CHECKOUT = new CheckoutId(UUID.fromString("3c1d2e4f-5a6b-4c7d-8e9f-0a1b2c3d4e5f"));
    private static final Principal CALLER = BINAY.value()::toString;
    private static final Instant PLACED_AT = Instant.parse("2026-12-05T04:32:00Z");
    private static final OrderDetails ORDER = new OrderDetails(
            new OrderId(UUID.fromString("9d8c7b6a-5f4e-4d3c-8b2a-1f0e9d8c7b6a")), STORE, OrderStatus.CONFIRMED,
            List.of(new OrderItemDetails(MILK, "Toned Milk", "500 ml", 2, rupees("27"), rupees("54"))),
            rupees("54"), PaymentMethod.CASH_ON_DELIVERY, HOME, PLACED_AT,
            List.of(new OrderStatusChange(OrderStatus.CONFIRMED, PLACED_AT)));

    @Autowired
    private MockMvc mockMvc;
    @MockitoBean
    private OrderService orderService;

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
                .andExpect(jsonPath("$.history[0].status").value("CONFIRMED"));
        mockMvc.perform(placeOrder())
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist(HttpHeaders.LOCATION))
                .andExpect(jsonPath("$.id").value(id));
        verify(orderService, times(2))
                .placeOrder(new PlaceOrderCommand(BINAY, CHECKOUT, PaymentMethod.CASH_ON_DELIVERY));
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
        when(orderService.changeStatus(ORDER.id(), OrderStatus.PICKING)).thenReturn(Result.success(ORDER));
        when(orderService.changeStatus(ORDER.id(), OrderStatus.DELIVERED)).thenReturn(Result.failure(
                new OrderChangeFailure.NotAllowed(ORDER.id(), OrderStatus.CONFIRMED, OrderStatus.DELIVERED)));

        mockMvc.perform(get("/api/v1/admin/orders").param("storeId", STORE.value().toString())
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

    private static MockHttpServletRequestBuilder placeOrder() {
        return post("/api/v1/orders").principal(CALLER)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"checkoutId": "%s", "paymentMethod": "CASH_ON_DELIVERY"}""".formatted(CHECKOUT.value()));
    }

    private static MockHttpServletRequestBuilder changeStatus(String status) {
        return post("/api/v1/admin/orders/{orderId}/status", ORDER.id().value())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"status": "%s"}""".formatted(status));
    }
}