package com.binaydungdung.quickcommerce.storenetwork.controllers;

import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import com.binaydungdung.quickcommerce.storenetwork.api.AddDarkStoreCommand;
import com.binaydungdung.quickcommerce.storenetwork.api.AssignOperatorFailure;
import com.binaydungdung.quickcommerce.storenetwork.api.DarkStoreDetails;
import com.binaydungdung.quickcommerce.storenetwork.api.OpeningHours;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreNetworkService;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreOperatorDetails;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreOperatorService;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreStatus;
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
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static com.binaydungdung.quickcommerce.storenetwork.TestStores.KOLKATA;
import static com.binaydungdung.quickcommerce.storenetwork.TestStores.KORAMANGALA;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Request mapping, validation and the JSON shape. The admin role is checked by the server's security rules. */
@WebMvcTest(AdminStoreController.class)
@AutoConfigureMockMvc(addFilters = false)
class AdminStoreControllerTest {

    private static final UUID STORE_ID = UUID.fromString("8a0f6f43-4b8e-4f0e-9a52-3f1d0c6d2b11");
    private static final List<OpeningHours> HOURS = List.of(
            new OpeningHours(DayOfWeek.MONDAY, LocalTime.of(6, 0), LocalTime.of(2, 0)),
            new OpeningHours(DayOfWeek.SUNDAY, LocalTime.of(0, 0), LocalTime.of(0, 0)));
    private static final DarkStoreDetails STORE = new DarkStoreDetails(new StoreId(STORE_ID), "Koramangala 5th Block",
            "80 Feet Road, Koramangala, Bengaluru", KORAMANGALA, 3000, KOLKATA, StoreStatus.ACTIVE, HOURS,
            Instant.parse("2026-12-02T04:30:00Z"));
    private static final AccountId ADMIN = new AccountId(UUID.fromString("4c2f8d61-0b6e-4a8e-9a57-2f0d3c8b1e01"));
    private static final Principal CALLER = ADMIN.value()::toString;
    private static final AccountId BINAY = new AccountId(UUID.fromString("0f3c9a52-7d1e-4b6a-8c2f-5e9d1a7b3c40"));
    private static final StoreOperatorDetails OPERATOR = new StoreOperatorDetails(new StoreId(STORE_ID), BINAY, ADMIN,
            Instant.parse("2026-12-03T05:00:00Z"));

    @Autowired
    private MockMvc mockMvc;
    @MockitoBean
    private StoreNetworkService storeNetworkService;
    @MockitoBean
    private StoreOperatorService storeOperatorService;

    @Test
    void addDarkStoreShouldReturn201WithLocationAndDetails() throws Exception {
        when(storeNetworkService.addDarkStore(any())).thenReturn(STORE);

        addStore(validBody())
                .andExpect(status().isCreated())
                .andExpect(header().string(HttpHeaders.LOCATION, "http://localhost/api/v1/admin/stores/" + STORE_ID))
                .andExpect(jsonPath("$.id").value(STORE_ID.toString()))
                .andExpect(jsonPath("$.name").value("Koramangala 5th Block"))
                .andExpect(jsonPath("$.latitude").value(12.9352))
                .andExpect(jsonPath("$.longitude").value(77.6245))
                .andExpect(jsonPath("$.serviceRadiusMeters").value(3000))
                .andExpect(jsonPath("$.timeZone").value("Asia/Kolkata"))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.openingHours[0].day").value("MONDAY"))
                .andExpect(jsonPath("$.openingHours[0].opensAt").value("06:00"))
                .andExpect(jsonPath("$.openingHours[0].closesAt").value("02:00"))
                .andExpect(jsonPath("$.createdAt").value("2026-12-02T04:30:00Z"));

        verify(storeNetworkService).addDarkStore(new AddDarkStoreCommand("Koramangala 5th Block",
                "80 Feet Road, Koramangala, Bengaluru", KORAMANGALA, 3000, KOLKATA, HOURS));
    }

    @Test
    void addDarkStoreWhenFieldsMissingOrOutOfRangeShouldReturn400() throws Exception {
        addStore(validBody().replace("\"name\": \"Koramangala 5th Block\"", "\"name\": \" \""))
                .andExpect(status().isBadRequest());
        addStore(validBody().replace("12.9352", "91")).andExpect(status().isBadRequest());
        addStore(validBody().replace("77.6245", "-181")).andExpect(status().isBadRequest());
        addStore(validBody().replace("3000", "99")).andExpect(status().isBadRequest());
        addStore(validBody().replace("3000", "15001")).andExpect(status().isBadRequest());
        addStore(validBody().replace("\"timeZone\": \"Asia/Kolkata\",", "")).andExpect(status().isBadRequest());

        verifyNoInteractions(storeNetworkService);
    }

    @Test
    void addDarkStoreWhenOpeningHoursEmptyOrDayRepeatsShouldReturn400() throws Exception {
        addStore(validBody().replace("\"SUNDAY\"", "\"MONDAY\"")).andExpect(status().isBadRequest());
        addStore(validBody().replaceAll("(?s)\"openingHours\": \\[.*]", "\"openingHours\": []"))
                .andExpect(status().isBadRequest());
        addStore(validBody().replace("\"opensAt\": \"06:00\", ", "")).andExpect(status().isBadRequest());

        verifyNoInteractions(storeNetworkService);
    }

    @Test
    void addDarkStoreWhenTimeZoneDayOrTimeIsUnknownShouldReturn400() throws Exception {
        addStore(validBody().replace("Asia/Kolkata", "Asia/Nowhere")).andExpect(status().isBadRequest());
        addStore(validBody().replace("\"SUNDAY\"", "\"FUNDAY\"")).andExpect(status().isBadRequest());
        addStore(validBody().replace("\"06:00\"", "\"25:00\"")).andExpect(status().isBadRequest());

        verifyNoInteractions(storeNetworkService);
    }

    @Test
    void getDarkStoreShouldReturnStore() throws Exception {
        when(storeNetworkService.findDarkStore(new StoreId(STORE_ID))).thenReturn(Optional.of(STORE));

        mockMvc.perform(get("/api/v1/admin/stores/{id}", STORE_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(STORE_ID.toString()))
                .andExpect(jsonPath("$.openingHours[1].day").value("SUNDAY"))
                .andExpect(jsonPath("$.openingHours[1].opensAt").value("00:00"));
    }

    @Test
    void getDarkStoreWhenUnknownShouldReturn404WithCode() throws Exception {
        when(storeNetworkService.findDarkStore(any())).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/v1/admin/stores/{id}", UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("STORE_NOT_FOUND"));
    }

    @Test
    void getDarkStoreWhenIdIsNotUuidShouldReturn400() throws Exception {
        mockMvc.perform(get("/api/v1/admin/stores/not-a-uuid")).andExpect(status().isBadRequest());

        verifyNoInteractions(storeNetworkService);
    }

    @Test
    void assignOperatorShouldRecordCallingAdmin() throws Exception {
        when(storeOperatorService.assignOperator(any(), any(), any())).thenReturn(Result.success(OPERATOR));

        mockMvc.perform(put("/api/v1/admin/stores/{id}/operators/{accountId}", STORE_ID, BINAY.value())
                        .principal(CALLER))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.storeId").value(STORE_ID.toString()))
                .andExpect(jsonPath("$.accountId").value(BINAY.value().toString()))
                .andExpect(jsonPath("$.assignedBy").value(ADMIN.value().toString()))
                .andExpect(jsonPath("$.assignedAt").value("2026-12-03T05:00:00Z"));

        verify(storeOperatorService).assignOperator(new StoreId(STORE_ID), BINAY, ADMIN);
    }

    @Test
    void assignOperatorWhenStoreUnknownOrNoRoleShouldRefuse() throws Exception {
        when(storeOperatorService.assignOperator(any(), any(), any()))
                .thenReturn(Result.failure(new AssignOperatorFailure.StoreNotFound(new StoreId(STORE_ID))));
        mockMvc.perform(put("/api/v1/admin/stores/{id}/operators/{accountId}", STORE_ID, BINAY.value())
                        .principal(CALLER))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("STORE_NOT_FOUND"));

        when(storeOperatorService.assignOperator(any(), any(), any()))
                .thenReturn(Result.failure(new AssignOperatorFailure.NotAStoreOperator(BINAY)));
        mockMvc.perform(put("/api/v1/admin/stores/{id}/operators/{accountId}", STORE_ID, BINAY.value())
                        .principal(CALLER))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("NOT_A_STORE_OPERATOR"));
    }

    @Test
    void listOperatorsShouldListAndWhenStoreUnknownShouldReturn404() throws Exception {
        when(storeNetworkService.findDarkStore(new StoreId(STORE_ID))).thenReturn(Optional.of(STORE));
        when(storeOperatorService.listOperators(new StoreId(STORE_ID))).thenReturn(List.of(OPERATOR));

        mockMvc.perform(get("/api/v1/admin/stores/{id}/operators", STORE_ID))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].accountId").value(BINAY.value().toString()));

        mockMvc.perform(get("/api/v1/admin/stores/{id}/operators", UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("STORE_NOT_FOUND"));
    }

    @Test
    void removeOperatorShouldReturn204WhetherOrNotAssigned() throws Exception {
        when(storeOperatorService.removeOperator(any(), any())).thenReturn(false);

        mockMvc.perform(delete("/api/v1/admin/stores/{id}/operators/{accountId}", STORE_ID, BINAY.value()))
                .andExpect(status().isNoContent());

        verify(storeOperatorService).removeOperator(new StoreId(STORE_ID), BINAY);
    }

    private ResultActions addStore(String body) throws Exception {
        return mockMvc.perform(post("/api/v1/admin/stores").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static String validBody() {
        return """
                {
                  "name": "Koramangala 5th Block",
                  "address": "80 Feet Road, Koramangala, Bengaluru",
                  "latitude": 12.9352,
                  "longitude": 77.6245,
                  "serviceRadiusMeters": 3000,
                  "timeZone": "Asia/Kolkata",
                  "openingHours": [
                    {"day": "MONDAY", "opensAt": "06:00", "closesAt": "02:00"},
                    {"day": "SUNDAY", "opensAt": "00:00", "closesAt": "00:00"}
                  ]
                }""";
    }
}