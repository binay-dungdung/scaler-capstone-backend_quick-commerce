package com.binaydungdung.quickcommerce.delivery.controllers;

import com.binaydungdung.quickcommerce.delivery.api.DeliveryService;
import com.binaydungdung.quickcommerce.delivery.api.ServingStoreEstimate;
import com.binaydungdung.quickcommerce.shared.domain.geo.GeoPoint;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import com.binaydungdung.quickcommerce.storenetwork.api.ServiceabilityFailure;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Request mapping and the JSON shape. The server's security rules let anyone ask. */
@WebMvcTest(DeliveryEstimateController.class)
@AutoConfigureMockMvc(addFilters = false)
class DeliveryEstimateControllerTest {

    private static final StoreId STORE = new StoreId(UUID.fromString("8a0f6f43-4b8e-4f0e-9a52-3f1d0c6d2b11"));
    private static final GeoPoint HOME = new GeoPoint(12.9716, 77.6412);

    @Autowired
    private MockMvc mockMvc;
    @MockitoBean
    private DeliveryService deliveryService;

    @Test
    void estimateWhenLocationIsServedShouldReturnStoreAndMinutesAndNeverCache() throws Exception {
        when(deliveryService.estimateDelivery(HOME)).thenReturn(Result.success(
                new ServingStoreEstimate(STORE, "Koramangala", Duration.ofMinutes(14), false)));

        mockMvc.perform(estimate())
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.serviceable").value(true))
                .andExpect(jsonPath("$.storeId").value(STORE.value().toString()))
                .andExpect(jsonPath("$.storeName").value("Koramangala"))
                .andExpect(jsonPath("$.estimatedDeliveryMinutes").value(14))
                .andExpect(jsonPath("$.storeBusy").value(false))
                .andExpect(jsonPath("$.reason").doesNotExist())
                .andExpect(jsonPath("$.opensAt").doesNotExist());
    }

    @Test
    void estimateWhenLocationIsNotServedShouldReturn200WithReason() throws Exception {
        when(deliveryService.estimateDelivery(HOME))
                .thenReturn(Result.failure(new ServiceabilityFailure.NotServiceable()))
                .thenReturn(Result.failure(new ServiceabilityFailure.StoreClosed(STORE, "Koramangala",
                        Instant.parse("2026-12-09T01:30:00Z"))));

        mockMvc.perform(estimate())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.serviceable").value(false))
                .andExpect(jsonPath("$.reason").value("NOT_SERVICEABLE"))
                .andExpect(jsonPath("$.estimatedDeliveryMinutes").doesNotExist());
        mockMvc.perform(estimate())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reason").value("STORE_CLOSED"))
                .andExpect(jsonPath("$.storeId").value(STORE.value().toString()))
                .andExpect(jsonPath("$.opensAt").value("2026-12-09T01:30:00Z"))
                .andExpect(jsonPath("$.storeBusy").doesNotExist());
    }

    private static MockHttpServletRequestBuilder estimate() {
        return get("/api/v1/deliveries/estimate").param("latitude", "12.9716").param("longitude", "77.6412");
    }
}
