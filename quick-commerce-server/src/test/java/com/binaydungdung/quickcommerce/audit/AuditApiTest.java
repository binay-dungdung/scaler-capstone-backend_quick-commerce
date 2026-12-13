package com.binaydungdung.quickcommerce.audit;

import com.binaydungdung.quickcommerce.support.ServerTestBase;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.List;
import java.util.UUID;

import static com.binaydungdung.quickcommerce.messaging.testing.Eventually.eventually;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The audit log through the whole app: a change made through the API goes through the outbox and Kafka to the audit
 * module, and a platform admin finds it there with who made it and from where.
 */
class AuditApiTest extends ServerTestBase {

    private static final String ADMIN_ID = "4c2f8d61-0b6e-4a8e-9a57-2f0d3c8b1e01";

    @Autowired
    private MockMvc mockMvc;

    @Test
    void grantRoleShouldShowInAuditLogWithAdminAndClient() throws Exception {
        String account = staffAccount("CUSTOMER").toString();

        mockMvc.perform(put("/api/v1/admin/accounts/{id}/roles/RIDER", account).with(PLATFORM_ADMIN)
                        .header(HttpHeaders.USER_AGENT, "QuickCommerce-Admin/1.0"))
                .andExpect(status().isOk());

        eventually(() -> mockMvc.perform(get("/api/v1/admin/audit-records").with(PLATFORM_ADMIN)
                        .param("targetType", "account").param("targetId", account))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.records.length()").value(1))
                .andExpect(jsonPath("$.records[0].action").value("account.role-granted"))
                .andExpect(jsonPath("$.records[0].actor.type").value("ACCOUNT"))
                .andExpect(jsonPath("$.records[0].actor.accountId").value(ADMIN_ID))
                .andExpect(jsonPath("$.records[0].target.type").value("account"))
                .andExpect(jsonPath("$.records[0].target.id").value(account))
                .andExpect(jsonPath("$.records[0].details.role").value("RIDER"))
                .andExpect(jsonPath("$.records[0].ipAddress").value("127.0.0.1"))
                .andExpect(jsonPath("$.records[0].userAgent").value("QuickCommerce-Admin/1.0"))
                .andExpect(jsonPath("$.nextCursor").doesNotExist()));
    }

    @Test
    void searchAuditRecordsShouldPageNewestFirstWithCursor() throws Exception {
        String account = staffAccount("CUSTOMER").toString();
        for (String role : List.of("RIDER", "CATALOG_ADMIN", "CAMPAIGN_MANAGER")) {
            mockMvc.perform(put("/api/v1/admin/accounts/{id}/roles/{role}", account, role).with(PLATFORM_ADMIN))
                    .andExpect(status().isOk());
        }
        eventually(() -> mockMvc.perform(get("/api/v1/admin/audit-records").with(PLATFORM_ADMIN)
                        .param("targetType", "account").param("targetId", account))
                .andExpect(jsonPath("$.records.length()").value(3)));

        MvcResult first = mockMvc.perform(get("/api/v1/admin/audit-records").with(PLATFORM_ADMIN)
                        .param("targetType", "account").param("targetId", account).param("size", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.records.length()").value(2))
                .andExpect(jsonPath("$.records[0].details.role").value("CAMPAIGN_MANAGER"))
                .andExpect(jsonPath("$.records[1].details.role").value("CATALOG_ADMIN"))
                .andReturn();
        String cursor = JsonPath.read(first.getResponse().getContentAsString(), "$.nextCursor");
        assertThat(cursor).isNotBlank();

        mockMvc.perform(get("/api/v1/admin/audit-records").with(PLATFORM_ADMIN)
                        .param("targetType", "account").param("targetId", account).param("size", "2")
                        .param("cursor", cursor))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.records.length()").value(1))
                .andExpect(jsonPath("$.records[0].details.role").value("RIDER"))
                .andExpect(jsonPath("$.nextCursor").doesNotExist());
        mockMvc.perform(get("/api/v1/admin/audit-records").with(PLATFORM_ADMIN)
                        .param("actorId", ADMIN_ID).param("action", "account.role-granted"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.records.length()").value(greaterThanOrEqualTo(3)));
    }

    @Test
    void searchAuditRecordsWhenQueryIsWrongShouldReturn400() throws Exception {
        mockMvc.perform(get("/api/v1/admin/audit-records").with(PLATFORM_ADMIN)
                        .param("targetId", UUID.randomUUID().toString()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("TARGET_TYPE_REQUIRED"));
        mockMvc.perform(get("/api/v1/admin/audit-records").with(PLATFORM_ADMIN)
                        .param("from", "2026-12-12T10:00:00Z").param("to", "2026-12-12T09:00:00Z"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_TIME_RANGE"));
        mockMvc.perform(get("/api/v1/admin/audit-records").with(PLATFORM_ADMIN).param("cursor", "not-a-cursor"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_CURSOR"));
    }

    @Test
    void searchAuditRecordsWhenNotPlatformAdminShouldReturn403() throws Exception {
        mockMvc.perform(get("/api/v1/admin/audit-records")).andExpect(status().isUnauthorized());
        for (String role : new String[]{"CUSTOMER", "RIDER", "STORE_OPERATOR", "CATALOG_ADMIN", "CAMPAIGN_MANAGER"}) {
            mockMvc.perform(get("/api/v1/admin/audit-records").with(user(UUID.randomUUID().toString()).roles(role)))
                    .andExpect(status().isForbidden());
        }
    }
}
