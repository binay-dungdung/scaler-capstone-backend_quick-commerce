package com.binaydungdung.quickcommerce.delivery.controllers;

import com.binaydungdung.quickcommerce.delivery.api.AddRiderFailure;
import com.binaydungdung.quickcommerce.delivery.api.RiderDetails;
import com.binaydungdung.quickcommerce.delivery.api.RiderService;
import com.binaydungdung.quickcommerce.delivery.api.RiderStatus;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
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
import org.springframework.test.web.servlet.ResultActions;

import java.security.Principal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Request mapping and the JSON shape. The roles are checked by the server's security rules; the caller here is a store
 * operator, named by their account id as the access token would name them, who runs the store unless a test says
 * otherwise.
 */
@WebMvcTest(AdminRiderController.class)
@AutoConfigureMockMvc(addFilters = false)
class AdminRiderControllerTest {

    private static final StoreId STORE = new StoreId(UUID.fromString("8a0f6f43-4b8e-4f0e-9a52-3f1d0c6d2b11"));
    private static final AccountId OPERATOR = new AccountId(UUID.fromString("0f3c9a52-7d1e-4b6a-8c2f-5e9d1a7b3c40"));
    private static final AccountId BINAY = new AccountId(UUID.fromString("5d6e7f80-91a2-4b3c-8d4e-5f6a7b8c9d01"));
    private static final Principal CALLER = OPERATOR.value()::toString;
    private static final Instant ADDED_AT = Instant.parse("2026-12-09T04:30:00Z");
    private static final Instant STARTED_AT = Instant.parse("2026-12-09T05:00:00Z");

    @Autowired
    private MockMvc mockMvc;
    @MockitoBean
    private RiderService riderService;
    @MockitoBean
    private StoreOperatorService storeOperators;

    @BeforeEach
    void theCallerRunsTheStore() {
        when(storeOperators.runsStore(new StoreStaff(OPERATOR, false), STORE)).thenReturn(true);
    }

    @Test
    void listRidersShouldReturnStoresRiders() throws Exception {
        when(riderService.listRiders(STORE)).thenReturn(List.of(
                new RiderDetails(BINAY, STORE, RiderStatus.AVAILABLE, STARTED_AT, OPERATOR, ADDED_AT)));

        mockMvc.perform(get("/api/v1/admin/stores/{storeId}/riders", STORE.value()).principal(CALLER))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].accountId").value(BINAY.value().toString()))
                .andExpect(jsonPath("$[0].storeId").value(STORE.value().toString()))
                .andExpect(jsonPath("$[0].status").value("AVAILABLE"))
                .andExpect(jsonPath("$[0].statusChangedAt").value("2026-12-09T05:00:00Z"))
                .andExpect(jsonPath("$[0].addedBy").value(OPERATOR.value().toString()))
                .andExpect(jsonPath("$[0].addedAt").value("2026-12-09T04:30:00Z"));
    }

    @Test
    void addRiderShouldPassCallerAsAddedBy() throws Exception {
        when(riderService.addRider(STORE, BINAY, OPERATOR)).thenReturn(Result.success(
                new RiderDetails(BINAY, STORE, RiderStatus.OFF_DUTY, ADDED_AT, OPERATOR, ADDED_AT)));

        mockMvc.perform(put("/api/v1/admin/stores/{storeId}/riders/{accountId}", STORE.value(), BINAY.value())
                        .principal(CALLER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accountId").value(BINAY.value().toString()))
                .andExpect(jsonPath("$.status").value("OFF_DUTY"));

        verify(riderService).addRider(STORE, BINAY, OPERATOR);
    }

    @Test
    void addRiderWhenServiceFailsShouldReturnEachFailuresCode() throws Exception {
        when(riderService.addRider(STORE, BINAY, OPERATOR))
                .thenReturn(Result.failure(new AddRiderFailure.StoreNotFound(STORE)));
        add().andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("STORE_NOT_FOUND"));

        when(riderService.addRider(STORE, BINAY, OPERATOR))
                .thenReturn(Result.failure(new AddRiderFailure.NotARider(BINAY)));
        add().andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("NOT_A_RIDER"));

        when(riderService.addRider(STORE, BINAY, OPERATOR)).thenReturn(Result.failure(
                new AddRiderFailure.AtAnotherStore(BINAY, new StoreId(UUID.randomUUID()))));
        add().andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("RIDER_AT_ANOTHER_STORE"));
    }

    @Test
    void removeRiderShouldReturn204OrRiderNotFound() throws Exception {
        when(riderService.removeRider(STORE, BINAY)).thenReturn(true);
        remove().andExpect(status().isNoContent());

        when(riderService.removeRider(STORE, BINAY)).thenReturn(false);
        remove().andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RIDER_NOT_FOUND"));
    }

    @Test
    void ridersWhenOperatorDoesNotRunStoreShouldRefuseBeforeService() throws Exception {
        UUID otherStore = UUID.randomUUID();

        mockMvc.perform(get("/api/v1/admin/stores/{storeId}/riders", otherStore).principal(CALLER))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("STORE_NOT_RUN_BY_CALLER"));
        mockMvc.perform(put("/api/v1/admin/stores/{storeId}/riders/{accountId}", otherStore, BINAY.value())
                        .principal(CALLER))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("STORE_NOT_RUN_BY_CALLER"));
        mockMvc.perform(delete("/api/v1/admin/stores/{storeId}/riders/{accountId}", otherStore, BINAY.value())
                        .principal(CALLER))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("STORE_NOT_RUN_BY_CALLER"));

        verifyNoInteractions(riderService);
    }

    @Test
    void listRidersWhenPlatformAdminShouldAllowAnyStore() throws Exception {
        UUID otherStore = UUID.randomUUID();
        when(storeOperators.runsStore(new StoreStaff(OPERATOR, true), new StoreId(otherStore))).thenReturn(true);

        mockMvc.perform(get("/api/v1/admin/stores/{storeId}/riders", otherStore).principal(CALLER)
                        .with(request -> {
                            request.addUserRole("PLATFORM_ADMIN");
                            return request;
                        }))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isEmpty());
    }

    @Test
    void addRiderWhenIdIsInvalidShouldReturn400() throws Exception {
        mockMvc.perform(put("/api/v1/admin/stores/{storeId}/riders/{accountId}", STORE.value(), "not-a-uuid")
                        .principal(CALLER))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(riderService);
    }

    private ResultActions add() throws Exception {
        return mockMvc.perform(put("/api/v1/admin/stores/{storeId}/riders/{accountId}", STORE.value(), BINAY.value())
                .principal(CALLER));
    }

    private ResultActions remove() throws Exception {
        return mockMvc.perform(delete("/api/v1/admin/stores/{storeId}/riders/{accountId}", STORE.value(),
                BINAY.value()).principal(CALLER));
    }
}
