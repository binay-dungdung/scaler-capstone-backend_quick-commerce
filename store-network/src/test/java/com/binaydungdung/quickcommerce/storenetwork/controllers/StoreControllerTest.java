package com.binaydungdung.quickcommerce.storenetwork.controllers;

import com.binaydungdung.quickcommerce.shared.domain.geo.GeoPoint;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import com.binaydungdung.quickcommerce.storenetwork.api.ServiceabilityFailure;
import com.binaydungdung.quickcommerce.storenetwork.api.ServingStore;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreNetworkService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(StoreController.class)
@AutoConfigureMockMvc(addFilters = false)
class StoreControllerTest {

    private static final StoreId STORE_ID = new StoreId(UUID.fromString("8a0f6f43-4b8e-4f0e-9a52-3f1d0c6d2b11"));

    @Autowired
    private MockMvc mockMvc;
    @MockitoBean
    private StoreNetworkService storeNetworkService;

    @Test
    void findServingStoreWhenServedShouldReturnStoreAndDistance() throws Exception {
        when(storeNetworkService.findServingStore(any()))
                .thenReturn(Result.success(new ServingStore(STORE_ID, "Koramangala", 1200)));

        mockMvc.perform(get("/api/v1/stores/serving").param("latitude", "12.9352").param("longitude", "77.6245"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.serviceable").value(true))
                .andExpect(jsonPath("$.storeId").value(STORE_ID.value().toString()))
                .andExpect(jsonPath("$.storeName").value("Koramangala"))
                .andExpect(jsonPath("$.distanceMeters").value(1200))
                .andExpect(jsonPath("$.reason").doesNotExist())
                .andExpect(jsonPath("$.opensAt").doesNotExist());

        verify(storeNetworkService).findServingStore(new GeoPoint(12.9352, 77.6245));
    }

    @Test
    void findServingStoreWhenNoStoreCoversShouldReturnNotServiceable() throws Exception {
        when(storeNetworkService.findServingStore(any()))
                .thenReturn(Result.failure(new ServiceabilityFailure.NotServiceable()));

        mockMvc.perform(get("/api/v1/stores/serving").param("latitude", "12.2958").param("longitude", "76.6394"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.serviceable").value(false))
                .andExpect(jsonPath("$.reason").value("NOT_SERVICEABLE"))
                .andExpect(jsonPath("$.storeId").doesNotExist())
                .andExpect(jsonPath("$.opensAt").doesNotExist());
    }

    @Test
    void findServingStoreWhenStoresClosedShouldSayWhenFirstOpens() throws Exception {
        when(storeNetworkService.findServingStore(any())).thenReturn(Result.failure(
                new ServiceabilityFailure.StoreClosed(STORE_ID, "Koramangala", Instant.parse("2026-12-03T00:30:00Z"))));

        mockMvc.perform(get("/api/v1/stores/serving").param("latitude", "12.9352").param("longitude", "77.6245"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.serviceable").value(false))
                .andExpect(jsonPath("$.reason").value("STORE_CLOSED"))
                .andExpect(jsonPath("$.storeId").value(STORE_ID.value().toString()))
                .andExpect(jsonPath("$.storeName").value("Koramangala"))
                .andExpect(jsonPath("$.opensAt").value("2026-12-03T00:30:00Z"))
                .andExpect(jsonPath("$.distanceMeters").doesNotExist());
    }

    @Test
    void findServingStoreWhenCoordinateMissingNonNumericOrOutOfRangeShouldReturn400() throws Exception {
        mockMvc.perform(get("/api/v1/stores/serving").param("latitude", "12.9352"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/stores/serving").param("latitude", "abc").param("longitude", "77.6245"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/stores/serving").param("latitude", "90.5").param("longitude", "77.6245"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/v1/stores/serving").param("latitude", "12.9352").param("longitude", "180.5"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(storeNetworkService);
    }
}