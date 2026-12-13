package com.binaydungdung.quickcommerce.identity;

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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Giving and taking roles and putting store operators in stores, through the whole app with real access tokens: the
 * account registers like a person, and its tokens show the roles a platform admin gave it.
 */
class AdminAccountApiTest extends ServerTestBase {

    private static final String PASSWORD = "long-enough";
    private static final String ADMIN_ID = "4c2f8d61-0b6e-4a8e-9a57-2f0d3c8b1e01";

    @Autowired
    private MockMvc mockMvc;

    @Test
    void grantRoleWhenStoreOperatorShouldLetAccountRunAssignedStore() throws Exception {
        MvcResult registered = register("binay+operator@example.com", PASSWORD, "Binay")
                .andExpect(status().isCreated()).andReturn();
        String account = accountIdOf("binay+operator@example.com");
        String store = addStore();

        mockMvc.perform(put("/api/v1/admin/accounts/{id}/roles/STORE_OPERATOR", account).with(PLATFORM_ADMIN))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.roles.length()").value(2))
                .andExpect(jsonPath("$.roles[0]").value("CUSTOMER"))
                .andExpect(jsonPath("$.roles[1]").value("STORE_OPERATOR"));
        mockMvc.perform(put("/api/v1/admin/stores/{id}/operators/{accountId}", store, account).with(PLATFORM_ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.storeId").value(store))
                .andExpect(jsonPath("$.accountId").value(account))
                .andExpect(jsonPath("$.assignedBy").value(ADMIN_ID));

        String oldToken = bearer(registered);
        mockMvc.perform(get("/api/v1/admin/my-stores").header(HttpHeaders.AUTHORIZATION, oldToken))
                .andExpect(status().isForbidden());
        String newToken = bearer(refresh(JsonPath.read(registered.getResponse().getContentAsString(),
                "$.refreshToken")));
        mockMvc.perform(get("/api/v1/admin/my-stores").header(HttpHeaders.AUTHORIZATION, newToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(store));
        mockMvc.perform(get("/api/v1/admin/orders").header(HttpHeaders.AUTHORIZATION, newToken)
                        .param("storeId", store).param("status", "CONFIRMED"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/admin/orders").header(HttpHeaders.AUTHORIZATION, newToken)
                        .param("storeId", addStore()).param("status", "CONFIRMED"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("STORE_NOT_RUN_BY_CALLER"));

        mockMvc.perform(get("/api/v1/admin/accounts/{id}/role-changes", account).with(PLATFORM_ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].role").value("STORE_OPERATOR"))
                .andExpect(jsonPath("$[0].change").value("GRANTED"))
                .andExpect(jsonPath("$[0].changedBy").value(ADMIN_ID));
    }

    @Test
    void revokeRoleShouldEndSessionsAndRemoveStores() throws Exception {
        MvcResult registered = register("binay+former-operator@example.com", PASSWORD, "Binay")
                .andExpect(status().isCreated()).andReturn();
        String account = accountIdOf("binay+former-operator@example.com");
        String store = addStore();
        mockMvc.perform(put("/api/v1/admin/accounts/{id}/roles/STORE_OPERATOR", account).with(PLATFORM_ADMIN))
                .andExpect(status().isOk());
        mockMvc.perform(put("/api/v1/admin/stores/{id}/operators/{accountId}", store, account).with(PLATFORM_ADMIN))
                .andExpect(status().isOk());
        String token = bearer(refresh(JsonPath.read(registered.getResponse().getContentAsString(), "$.refreshToken")));

        mockMvc.perform(delete("/api/v1/admin/accounts/{id}/roles/STORE_OPERATOR", account).with(PLATFORM_ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.roles.length()").value(1))
                .andExpect(jsonPath("$.roles[0]").value("CUSTOMER"));

        mockMvc.perform(get("/api/v1/admin/my-stores").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/admin/stores/{id}/operators", store).with(PLATFORM_ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isEmpty());
        mockMvc.perform(get("/api/v1/admin/accounts/{id}/role-changes", account).with(PLATFORM_ADMIN))
                .andExpect(jsonPath("$[0].change").value("REVOKED"))
                .andExpect(jsonPath("$[1].change").value("GRANTED"));

        mockMvc.perform(put("/api/v1/admin/accounts/{id}/roles/STORE_OPERATOR", account).with(PLATFORM_ADMIN))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/admin/stores/{id}/operators", store).with(PLATFORM_ADMIN))
                .andExpect(jsonPath("$").isEmpty());
    }

    @Test
    void assignOperatorWhenAccountIsNotStoreOperatorShouldRefuse() throws Exception {
        register("binay+customer-only@example.com", PASSWORD, "Binay").andExpect(status().isCreated());
        String account = accountIdOf("binay+customer-only@example.com");
        String store = addStore();

        mockMvc.perform(put("/api/v1/admin/stores/{id}/operators/{accountId}", store, account).with(PLATFORM_ADMIN))
                .andExpect(status().isConflict())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("NOT_A_STORE_OPERATOR"));
        mockMvc.perform(put("/api/v1/admin/stores/{id}/operators/{accountId}", store, UUID.randomUUID())
                        .with(PLATFORM_ADMIN))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("NOT_A_STORE_OPERATOR"));
        mockMvc.perform(put("/api/v1/admin/stores/{id}/operators/{accountId}", UUID.randomUUID(), account)
                        .with(PLATFORM_ADMIN))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("STORE_NOT_FOUND"));
        mockMvc.perform(delete("/api/v1/admin/stores/{id}/operators/{accountId}", store, account).with(PLATFORM_ADMIN))
                .andExpect(status().isNoContent());
    }

    @Test
    void getAccountShouldFindByIdOrEmailAndWhenUnknownShouldReturn404() throws Exception {
        register("binay+lookup@example.com", PASSWORD, "Binay").andExpect(status().isCreated());
        String account = accountIdOf("Binay+Lookup@Example.com");

        mockMvc.perform(get("/api/v1/admin/accounts/{id}", account).with(PLATFORM_ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value("binay+lookup@example.com"))
                .andExpect(jsonPath("$.displayName").value("Binay"))
                .andExpect(jsonPath("$.locked").value(false))
                .andExpect(jsonPath("$.passwordHash").doesNotExist());
        mockMvc.perform(get("/api/v1/admin/accounts").with(PLATFORM_ADMIN).param("email", "nobody@example.com"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ACCOUNT_NOT_FOUND"));
        mockMvc.perform(put("/api/v1/admin/accounts/{id}/roles/RIDER", UUID.randomUUID()).with(PLATFORM_ADMIN))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ACCOUNT_NOT_FOUND"));
        mockMvc.perform(put("/api/v1/admin/accounts/{id}/roles/SUPER_USER", account).with(PLATFORM_ADMIN))
                .andExpect(status().isBadRequest());
    }

    @Test
    void getMyAccountShouldShowNewRoleBeforeToken() throws Exception {
        MvcResult registered = register("binay+me@example.com", PASSWORD, "Binay")
                .andExpect(status().isCreated()).andReturn();
        String account = accountIdOf("binay+me@example.com");
        String token = bearer(registered);

        mockMvc.perform(get("/api/v1/accounts/me").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.id").value(account))
                .andExpect(jsonPath("$.email").value("binay+me@example.com"))
                .andExpect(jsonPath("$.displayName").value("Binay"))
                .andExpect(jsonPath("$.roles.length()").value(1))
                .andExpect(jsonPath("$.roles[0]").value("CUSTOMER"));
        mockMvc.perform(put("/api/v1/admin/accounts/{id}/roles/CATALOG_ADMIN", account).with(PLATFORM_ADMIN))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/accounts/me").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.roles[0]").value("CATALOG_ADMIN"))
                .andExpect(jsonPath("$.roles[1]").value("CUSTOMER"));
        mockMvc.perform(get("/api/v1/accounts/me"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void revokeRoleWhenOwnAdminRoleShouldReturn409() throws Exception {
        mockMvc.perform(delete("/api/v1/admin/accounts/{id}/roles/PLATFORM_ADMIN", ADMIN_ID).with(PLATFORM_ADMIN))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CANNOT_REVOKE_OWN_ADMIN_ROLE"));
    }

    @Test
    void adminAccountEndpointsWhenNotPlatformAdminShouldReturn403() throws Exception {
        String account = UUID.randomUUID().toString();
        String store = UUID.randomUUID().toString();

        mockMvc.perform(get("/api/v1/admin/accounts/{id}", account)).andExpect(status().isUnauthorized());
        for (String role : new String[]{"CUSTOMER", "RIDER", "STORE_OPERATOR", "CATALOG_ADMIN", "CAMPAIGN_MANAGER"}) {
            RequestPostProcessor caller = user(UUID.randomUUID().toString()).roles(role);
            mockMvc.perform(get("/api/v1/admin/accounts/{id}", account).with(caller))
                    .andExpect(status().isForbidden());
            mockMvc.perform(put("/api/v1/admin/accounts/{id}/roles/PLATFORM_ADMIN", account).with(caller))
                    .andExpect(status().isForbidden());
            mockMvc.perform(put("/api/v1/admin/stores/{id}/operators/{accountId}", store, account).with(caller))
                    .andExpect(status().isForbidden());
        }
        for (String role : new String[]{"CUSTOMER", "RIDER", "CATALOG_ADMIN", "CAMPAIGN_MANAGER"}) {
            mockMvc.perform(get("/api/v1/admin/my-stores").with(user(UUID.randomUUID().toString()).roles(role)))
                    .andExpect(status().isForbidden());
        }
    }

    private String accountIdOf(String email) throws Exception {
        MvcResult found = mockMvc.perform(get("/api/v1/admin/accounts").with(PLATFORM_ADMIN).param("email", email))
                .andExpect(status().isOk())
                .andReturn();
        return JsonPath.read(found.getResponse().getContentAsString(), "$.id");
    }

    private MvcResult refresh(String refreshToken) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/refresh")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"refreshToken": "%s"}""".formatted(refreshToken)))
                .andExpect(status().isOk())
                .andReturn();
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
                                  "name": "Account admin test store",
                                  "address": "Far away",
                                  "latitude": -70.0,
                                  "longitude": 30.0,
                                  "serviceRadiusMeters": 1000,
                                  "timeZone": "Asia/Kolkata",
                                  "openingHours": [%s]
                                }""".formatted(hours)))
                .andExpect(status().isCreated())
                .andReturn();
        return JsonPath.read(result.getResponse().getContentAsString(), "$.id");
    }

    private static String bearer(MvcResult tokens) throws Exception {
        return "Bearer " + JsonPath.read(tokens.getResponse().getContentAsString(), "$.accessToken");
    }
}
