package com.binaydungdung.quickcommerce.delivery.controllers;

import com.binaydungdung.quickcommerce.delivery.api.DeliveryDetails;
import com.binaydungdung.quickcommerce.delivery.api.DeliveryStatus;
import com.binaydungdung.quickcommerce.delivery.api.DeliveryTracking;
import com.binaydungdung.quickcommerce.delivery.api.DeliveryTrackingService;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.ordering.api.OrderId;
import com.binaydungdung.quickcommerce.shared.domain.geo.GeoPoint;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.security.Principal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Request mapping and the JSON shape. The CUSTOMER role is checked by the server's security rules. */
@WebMvcTest(OrderDeliveryController.class)
@AutoConfigureMockMvc(addFilters = false)
class OrderDeliveryControllerTest {

    private static final StoreId STORE = new StoreId(UUID.fromString("8a0f6f43-4b8e-4f0e-9a52-3f1d0c6d2b11"));
    private static final OrderId ORDER = new OrderId(UUID.fromString("2b9d4c61-7e0a-4f3b-9c1d-8e5f6a7b0c12"));
    private static final AccountId BINAY = new AccountId(UUID.fromString("0f3c9a52-7d1e-4b6a-8c2f-5e9d1a7b3c40"));
    private static final AccountId RIDER = new AccountId(UUID.fromString("5d6e7f80-91a2-4b3c-8d4e-5f6a7b8c9d01"));
    private static final Principal CALLER = BINAY.value()::toString;

    @Autowired
    private MockMvc mockMvc;
    @MockitoBean
    private DeliveryTrackingService trackingService;

    @Test
    void trackDeliveryShouldShowRiderLocationButNotIdentity() throws Exception {
        DeliveryDetails delivery = new DeliveryDetails(ORDER, STORE, DeliveryStatus.PICKED_UP, RIDER,
                Instant.parse("2026-12-09T04:30:00Z"), Instant.parse("2026-12-09T04:31:00Z"),
                Instant.parse("2026-12-09T04:36:00Z"), null, 2);
        when(trackingService.trackDelivery(BINAY, ORDER)).thenReturn(Optional.of(new DeliveryTracking(delivery,
                new GeoPoint(12.95, 77.63), Instant.parse("2026-12-09T04:40:00Z"))));

        mockMvc.perform(get("/api/v1/orders/{orderId}/delivery", ORDER.value()).principal(CALLER))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.orderId").value(ORDER.value().toString()))
                .andExpect(jsonPath("$.status").value("PICKED_UP"))
                .andExpect(jsonPath("$.pickedUpAt").value("2026-12-09T04:36:00Z"))
                .andExpect(jsonPath("$.riderLocation.latitude").value(12.95))
                .andExpect(jsonPath("$.riderLocation.longitude").value(77.63))
                .andExpect(jsonPath("$.riderLocation.recordedAt").value("2026-12-09T04:40:00Z"))
                .andExpect(jsonPath("$.riderId").doesNotExist());
    }

    @Test
    void trackDeliveryWhenOrderHasNoDeliveryShouldReturn404() throws Exception {
        when(trackingService.trackDelivery(BINAY, ORDER)).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/v1/orders/{orderId}/delivery", ORDER.value()).principal(CALLER))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("DELIVERY_NOT_FOUND"));
    }
}
