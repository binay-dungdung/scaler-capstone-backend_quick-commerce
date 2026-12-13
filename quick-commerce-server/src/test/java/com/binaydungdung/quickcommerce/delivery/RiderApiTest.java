package com.binaydungdung.quickcommerce.delivery;

import com.binaydungdung.quickcommerce.support.ServerTestBase;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.UUID;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Riders put in stores by the people who run them, and starting and ending shifts, through the whole app. */
class RiderApiTest extends ServerTestBase {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void addRiderShouldLetRiderStartAndEndShift() throws Exception {
        String store = addStore();
        RequestPostProcessor operator = operatorOf(store);
        UUID riderId = staffAccount("RIDER");
        RequestPostProcessor rider = user(riderId.toString()).roles("RIDER");

        mockMvc.perform(get("/api/v1/riders/me").with(rider))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RIDER_NOT_FOUND"));
        mockMvc.perform(put("/api/v1/admin/stores/{id}/riders/{accountId}", store, riderId).with(operator))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.accountId").value(riderId.toString()))
                .andExpect(jsonPath("$.storeId").value(store))
                .andExpect(jsonPath("$.status").value("OFF_DUTY"));

        mockMvc.perform(post("/api/v1/riders/me/shift/start").with(rider))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("AVAILABLE"));
        mockMvc.perform(get("/api/v1/admin/stores/{id}/riders", store).with(operator))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].accountId").value(riderId.toString()))
                .andExpect(jsonPath("$[0].status").value("AVAILABLE"));
        mockMvc.perform(post("/api/v1/riders/me/shift/end").with(rider))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("OFF_DUTY"));
        mockMvc.perform(get("/api/v1/riders/me").with(rider))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.storeId").value(store))
                .andExpect(jsonPath("$.status").value("OFF_DUTY"));
    }

    @Test
    void addRiderWhenAtAnotherStoreShouldReturn409() throws Exception {
        String store = addStore();
        String otherStore = addStore();
        UUID riderId = staffAccount("RIDER");
        mockMvc.perform(put("/api/v1/admin/stores/{id}/riders/{accountId}", store, riderId).with(PLATFORM_ADMIN))
                .andExpect(status().isOk());

        mockMvc.perform(put("/api/v1/admin/stores/{id}/riders/{accountId}", otherStore, riderId)
                        .with(PLATFORM_ADMIN))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("RIDER_AT_ANOTHER_STORE"));
        mockMvc.perform(delete("/api/v1/admin/stores/{id}/riders/{accountId}", otherStore, riderId)
                        .with(PLATFORM_ADMIN))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RIDER_NOT_FOUND"));
        mockMvc.perform(delete("/api/v1/admin/stores/{id}/riders/{accountId}", store, riderId).with(PLATFORM_ADMIN))
                .andExpect(status().isNoContent());
        mockMvc.perform(put("/api/v1/admin/stores/{id}/riders/{accountId}", otherStore, riderId)
                        .with(PLATFORM_ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.storeId").value(otherStore));
    }

    @Test
    void addRiderWhenNotRiderOrUnknownStoreShouldRefuse() throws Exception {
        String store = addStore();
        UUID operatorId = staffAccount("STORE_OPERATOR");

        mockMvc.perform(put("/api/v1/admin/stores/{id}/riders/{accountId}", store, operatorId).with(PLATFORM_ADMIN))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("NOT_A_RIDER"));
        mockMvc.perform(put("/api/v1/admin/stores/{id}/riders/{accountId}", store, UUID.randomUUID())
                        .with(PLATFORM_ADMIN))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("NOT_A_RIDER"));
        mockMvc.perform(put("/api/v1/admin/stores/{id}/riders/{accountId}", UUID.randomUUID(),
                        staffAccount("RIDER")).with(PLATFORM_ADMIN))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("STORE_NOT_FOUND"));
    }

    @Test
    void revokeRoleWhenRiderShouldRemoveRiderFromStore() throws Exception {
        String store = addStore();
        UUID riderId = staffAccount("RIDER");
        mockMvc.perform(put("/api/v1/admin/stores/{id}/riders/{accountId}", store, riderId).with(PLATFORM_ADMIN))
                .andExpect(status().isOk());

        mockMvc.perform(delete("/api/v1/admin/accounts/{id}/roles/RIDER", riderId).with(PLATFORM_ADMIN))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/admin/stores/{id}/riders", store).with(PLATFORM_ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isEmpty());
    }

    @Test
    void ridersWhenOperatorDoesNotRunStoreShouldReturn403() throws Exception {
        String store = addStore();
        String otherStore = addStore();
        RequestPostProcessor operator = operatorOf(store);

        mockMvc.perform(get("/api/v1/admin/stores/{id}/riders", otherStore).with(operator))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("STORE_NOT_RUN_BY_CALLER"));
        mockMvc.perform(put("/api/v1/admin/stores/{id}/riders/{accountId}", otherStore, staffAccount("RIDER"))
                        .with(operator))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("STORE_NOT_RUN_BY_CALLER"));
    }

    @Test
    void riderEndpointsWhenRoleIsWrongShouldReturn403() throws Exception {
        String store = addStore();

        mockMvc.perform(get("/api/v1/riders/me")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/admin/stores/{id}/riders", store)).andExpect(status().isUnauthorized());
        for (String role : new String[]{"CUSTOMER", "STORE_OPERATOR", "CATALOG_ADMIN", "PLATFORM_ADMIN"}) {
            mockMvc.perform(post("/api/v1/riders/me/shift/start")
                            .with(user(UUID.randomUUID().toString()).roles(role)))
                    .andExpect(status().isForbidden());
        }
        for (String role : new String[]{"CUSTOMER", "RIDER", "CATALOG_ADMIN"}) {
            mockMvc.perform(get("/api/v1/admin/stores/{id}/riders", store)
                            .with(user(UUID.randomUUID().toString()).roles(role)))
                    .andExpect(status().isForbidden());
        }
        mockMvc.perform(get("/api/v1/admin/stores/{id}", store).with(operatorOf(store)))
                .andExpect(status().isForbidden());
    }

    private String addStore() throws Exception {
        StringBuilder hours = new StringBuilder();
        for (String day : new String[]{"MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY", "SATURDAY", "SUNDAY"}) {
            hours.append(hours.isEmpty() ? "" : ", ")
                    .append("{\"day\": \"%s\", \"opensAt\": \"00:00\", \"closesAt\": \"00:00\"}".formatted(day));
        }
        MvcResult result = mockMvc.perform(post("/api/v1/admin/stores").with(PLATFORM_ADMIN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Rider test store",
                                  "address": "Far away",
                                  "latitude": -71.0,
                                  "longitude": 31.0,
                                  "serviceRadiusMeters": 1000,
                                  "timeZone": "Asia/Kolkata",
                                  "openingHours": [%s]
                                }""".formatted(hours)))
                .andExpect(status().isCreated())
                .andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
    }
}
