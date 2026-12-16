package com.binaydungdung.quickcommerce.delivery.controllers;

import com.binaydungdung.quickcommerce.delivery.TestDelivery;
import com.binaydungdung.quickcommerce.delivery.api.DeliveryChangeFailure;
import com.binaydungdung.quickcommerce.delivery.api.DeliveryDetails;
import com.binaydungdung.quickcommerce.delivery.api.DeliveryService;
import com.binaydungdung.quickcommerce.delivery.api.DeliveryStatus;
import com.binaydungdung.quickcommerce.delivery.api.RiderDelivery;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.ordering.api.OrderDetails;
import com.binaydungdung.quickcommerce.ordering.api.OrderId;
import com.binaydungdung.quickcommerce.ordering.api.OrderStatus;
import com.binaydungdung.quickcommerce.ordering.api.PaymentMethod;
import com.binaydungdung.quickcommerce.shared.domain.geo.GeoPoint;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import com.binaydungdung.quickcommerce.storenetwork.api.DarkStoreDetails;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.security.Principal;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Request mapping and the JSON shape. The RIDER role is checked by the server's security rules. */
@WebMvcTest(RiderDeliveryController.class)
@AutoConfigureMockMvc(addFilters = false)
class RiderDeliveryControllerTest {

    private static final StoreId STORE = new StoreId(UUID.fromString("8a0f6f43-4b8e-4f0e-9a52-3f1d0c6d2b11"));
    private static final OrderId ORDER = new OrderId(UUID.fromString("2b9d4c61-7e0a-4f3b-9c1d-8e5f6a7b0c12"));
    private static final AccountId BINAY = new AccountId(UUID.fromString("5d6e7f80-91a2-4b3c-8d4e-5f6a7b8c9d01"));
    private static final Principal CALLER = BINAY.value()::toString;
    private static final Instant ASSIGNED_AT = Instant.parse("2026-12-09T04:31:00Z");
    private static final Instant PICKED_UP_AT = Instant.parse("2026-12-09T04:36:00Z");
    private static final DarkStoreDetails INDIRANAGAR = new DarkStoreDetails(STORE, "Indiranagar 100 Feet Road",
            "100 Feet Road, HAL 2nd Stage, Indiranagar, Bengaluru 560038", new GeoPoint(12.9784, 77.6408), 3000,
            ZoneId.of("Asia/Kolkata"), StoreStatus.ACTIVE, List.of(), Instant.parse("2026-12-01T00:00:00Z"));

    @Autowired
    private MockMvc mockMvc;
    @MockitoBean
    private DeliveryService deliveryService;

    @Test
    void currentDeliveryShouldShowStoreAddressItemsAndCashToCollect() throws Exception {
        OrderDetails order = TestDelivery.order(ORDER, STORE, AccountId.newId(), OrderStatus.PACKED);
        when(deliveryService.findCurrentDelivery(BINAY)).thenReturn(Optional.of(new RiderDelivery(
                delivery(DeliveryStatus.ASSIGNED, null), order, INDIRANAGAR)));

        mockMvc.perform(get("/api/v1/riders/me/delivery").principal(CALLER))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.delivery.orderId").value(ORDER.value().toString()))
                .andExpect(jsonPath("$.delivery.status").value("ASSIGNED"))
                .andExpect(jsonPath("$.delivery.assignedAt").value("2026-12-09T04:31:00Z"))
                .andExpect(jsonPath("$.store.name").value("Indiranagar 100 Feet Road"))
                .andExpect(jsonPath("$.store.address")
                        .value("100 Feet Road, HAL 2nd Stage, Indiranagar, Bengaluru 560038"))
                .andExpect(jsonPath("$.store.latitude").value(12.9784))
                .andExpect(jsonPath("$.store.longitude").value(77.6408))
                .andExpect(jsonPath("$.deliveryAddress.address").value(TestDelivery.HOME.text()))
                .andExpect(jsonPath("$.deliveryAddress.latitude").value(12.9716))
                .andExpect(jsonPath("$.items[0].name").value("Toned Milk"))
                .andExpect(jsonPath("$.items[0].packSize").value("500 ml"))
                .andExpect(jsonPath("$.items[0].quantity").value(2))
                .andExpect(jsonPath("$.paymentMethod").value("CASH_ON_DELIVERY"))
                .andExpect(jsonPath("$.cashToCollect.amount").value(54.00))
                .andExpect(jsonPath("$.cashToCollect.currency").value("INR"));
    }

    @Test
    void currentDeliveryWhenPaidOnlineShouldHaveNoCashToCollect() throws Exception {
        OrderDetails cash = TestDelivery.order(ORDER, STORE, AccountId.newId(), OrderStatus.PACKED);
        OrderDetails online = new OrderDetails(cash.id(), cash.storeId(), cash.status(), cash.items(), cash.total(),
                PaymentMethod.ONLINE, cash.deliveryAddress(), cash.placedAt(), cash.promisedBy(), cash.history(),
                null);
        when(deliveryService.findCurrentDelivery(BINAY)).thenReturn(Optional.of(new RiderDelivery(
                delivery(DeliveryStatus.ASSIGNED, null), online, INDIRANAGAR)));

        mockMvc.perform(get("/api/v1/riders/me/delivery").principal(CALLER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentMethod").value("ONLINE"))
                .andExpect(jsonPath("$.cashToCollect").doesNotExist());
    }

    @Test
    void currentDeliveryWhenRiderHasNoOrderShouldReturn404() throws Exception {
        when(deliveryService.findCurrentDelivery(BINAY)).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/v1/riders/me/delivery").principal(CALLER))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("NO_CURRENT_DELIVERY"));
    }

    @Test
    void pickUpAndDeliverShouldReturnDelivery() throws Exception {
        when(deliveryService.pickUp(BINAY, ORDER))
                .thenReturn(Result.success(delivery(DeliveryStatus.PICKED_UP, PICKED_UP_AT)));
        when(deliveryService.deliver(BINAY, ORDER))
                .thenReturn(Result.success(delivery(DeliveryStatus.DELIVERED, PICKED_UP_AT)));

        mockMvc.perform(post("/api/v1/riders/me/deliveries/{orderId}/pickup", ORDER.value()).principal(CALLER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PICKED_UP"))
                .andExpect(jsonPath("$.riderId").value(BINAY.value().toString()))
                .andExpect(jsonPath("$.pickedUpAt").value("2026-12-09T04:36:00Z"));
        mockMvc.perform(post("/api/v1/riders/me/deliveries/{orderId}/deliver", ORDER.value()).principal(CALLER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DELIVERED"));
    }

    @Test
    void pickUpAndDeliverWhenServiceFailsShouldReturnEachFailuresCode() throws Exception {
        when(deliveryService.pickUp(BINAY, ORDER))
                .thenReturn(Result.failure(new DeliveryChangeFailure.DeliveryNotFound(ORDER)));
        when(deliveryService.deliver(BINAY, ORDER)).thenReturn(Result.failure(
                new DeliveryChangeFailure.NotAllowed(ORDER, DeliveryStatus.ASSIGNED, DeliveryStatus.DELIVERED)));

        mockMvc.perform(post("/api/v1/riders/me/deliveries/{orderId}/pickup", ORDER.value()).principal(CALLER))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("DELIVERY_NOT_FOUND"));
        mockMvc.perform(post("/api/v1/riders/me/deliveries/{orderId}/deliver", ORDER.value()).principal(CALLER))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DELIVERY_STATUS_NOT_ALLOWED"));
    }

    private static DeliveryDetails delivery(DeliveryStatus status, Instant pickedUpAt) {
        return new DeliveryDetails(ORDER, STORE, status, BINAY, Instant.parse("2026-12-09T04:30:00Z"), ASSIGNED_AT,
                pickedUpAt, status == DeliveryStatus.DELIVERED ? Instant.parse("2026-12-09T04:50:00Z") : null, 2);
    }
}
