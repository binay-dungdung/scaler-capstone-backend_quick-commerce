package com.binaydungdung.quickcommerce.delivery.controllers;

import com.binaydungdung.quickcommerce.delivery.api.EndShiftFailure;
import com.binaydungdung.quickcommerce.delivery.api.RiderDetails;
import com.binaydungdung.quickcommerce.delivery.api.RiderLocationService;
import com.binaydungdung.quickcommerce.delivery.api.RiderService;
import com.binaydungdung.quickcommerce.delivery.api.RiderStatus;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.shared.domain.geo.GeoPoint;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.security.Principal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Request mapping and the JSON shape. The RIDER role is checked by the server's security rules. */
@WebMvcTest(RiderController.class)
@AutoConfigureMockMvc(addFilters = false)
class RiderControllerTest {

    private static final StoreId STORE = new StoreId(UUID.fromString("8a0f6f43-4b8e-4f0e-9a52-3f1d0c6d2b11"));
    private static final AccountId OPERATOR = new AccountId(UUID.fromString("0f3c9a52-7d1e-4b6a-8c2f-5e9d1a7b3c40"));
    private static final AccountId BINAY = new AccountId(UUID.fromString("5d6e7f80-91a2-4b3c-8d4e-5f6a7b8c9d01"));
    private static final Principal CALLER = BINAY.value()::toString;
    private static final Instant ADDED_AT = Instant.parse("2026-12-09T04:30:00Z");
    private static final Instant CHANGED_AT = Instant.parse("2026-12-09T05:00:00Z");

    @Autowired
    private MockMvc mockMvc;
    @MockitoBean
    private RiderService riderService;
    @MockitoBean
    private RiderLocationService locationService;

    @Test
    void getRiderShouldReturnStoreAndStatus() throws Exception {
        when(riderService.findRider(BINAY)).thenReturn(Optional.of(rider(RiderStatus.OFF_DUTY)));

        mockMvc.perform(get("/api/v1/riders/me").principal(CALLER))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.accountId").value(BINAY.value().toString()))
                .andExpect(jsonPath("$.storeId").value(STORE.value().toString()))
                .andExpect(jsonPath("$.status").value("OFF_DUTY"));
    }

    @Test
    void startAndEndShiftShouldReturnNewStatus() throws Exception {
        when(riderService.startShift(BINAY)).thenReturn(Optional.of(rider(RiderStatus.AVAILABLE)));
        when(riderService.endShift(BINAY)).thenReturn(Result.success(rider(RiderStatus.OFF_DUTY)));

        mockMvc.perform(post("/api/v1/riders/me/shift/start").principal(CALLER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("AVAILABLE"))
                .andExpect(jsonPath("$.statusChangedAt").value("2026-12-09T05:00:00Z"));
        mockMvc.perform(post("/api/v1/riders/me/shift/end").principal(CALLER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("OFF_DUTY"));
    }

    @Test
    void riderEndpointsWhenRiderNotAtStoreShouldReturn404() throws Exception {
        when(riderService.findRider(BINAY)).thenReturn(Optional.empty());
        when(riderService.startShift(BINAY)).thenReturn(Optional.empty());
        when(riderService.endShift(BINAY)).thenReturn(Result.failure(new EndShiftFailure.NotARider(BINAY)));

        mockMvc.perform(get("/api/v1/riders/me").principal(CALLER))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("RIDER_NOT_FOUND"));
        mockMvc.perform(post("/api/v1/riders/me/shift/start").principal(CALLER))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RIDER_NOT_FOUND"));
        mockMvc.perform(post("/api/v1/riders/me/shift/end").principal(CALLER))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RIDER_NOT_FOUND"));
    }

    @Test
    void endShiftWhenRiderCarriesOrderShouldReturn409() throws Exception {
        when(riderService.endShift(BINAY)).thenReturn(Result.failure(new EndShiftFailure.OnDelivery(BINAY)));

        mockMvc.perform(post("/api/v1/riders/me/shift/end").principal(CALLER))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("RIDER_ON_DELIVERY"));
    }

    @Test
    void recordLocationShouldShareLocationOrSayCallerIsNotRider() throws Exception {
        when(locationService.shareLocation(BINAY, new GeoPoint(12.9352, 77.6245))).thenReturn(true);

        location("{\"latitude\": 12.9352, \"longitude\": 77.6245}").andExpect(status().isNoContent());
        verify(locationService).shareLocation(BINAY, new GeoPoint(12.9352, 77.6245));

        when(locationService.shareLocation(BINAY, new GeoPoint(12.9, 77.6))).thenReturn(false);
        location("{\"latitude\": 12.9, \"longitude\": 77.6}").andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RIDER_NOT_FOUND"));
    }

    @Test
    void recordLocationWhenLocationIsInvalidShouldReturn400() throws Exception {
        location("{\"latitude\": 91, \"longitude\": 77.6}").andExpect(status().isBadRequest());
        location("{\"latitude\": 12.9, \"longitude\": -181}").andExpect(status().isBadRequest());
        location("{\"latitude\": 12.9}").andExpect(status().isBadRequest());

        verify(locationService, never()).shareLocation(any(), any());
    }

    private ResultActions location(String body) throws Exception {
        return mockMvc.perform(post("/api/v1/riders/me/location").principal(CALLER)
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static RiderDetails rider(RiderStatus status) {
        return new RiderDetails(BINAY, STORE, status, CHANGED_AT, OPERATOR, ADDED_AT);
    }
}
