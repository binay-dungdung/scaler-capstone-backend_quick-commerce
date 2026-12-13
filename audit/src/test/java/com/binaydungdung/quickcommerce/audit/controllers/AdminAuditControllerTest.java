package com.binaydungdung.quickcommerce.audit.controllers;

import com.binaydungdung.quickcommerce.audit.api.AuditCursor;
import com.binaydungdung.quickcommerce.audit.api.AuditRecordDetails;
import com.binaydungdung.quickcommerce.audit.api.AuditRecordPage;
import com.binaydungdung.quickcommerce.audit.api.AuditSearch;
import com.binaydungdung.quickcommerce.audit.api.AuditService;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Security filters are off here; the server's tests check that only platform admins get in. */
@WebMvcTest(AdminAuditController.class)
@AutoConfigureMockMvc(addFilters = false)
class AdminAuditControllerTest {

    private static final UUID ADMIN = UUID.fromString("4c2f8d61-0b6e-4a8e-9a57-2f0d3c8b1e01");
    private static final UUID BINAY = UUID.fromString("9d8c7b6a-5f4e-4d3c-8b2a-1f0e9d8c7b6a");
    private static final Instant AT = Instant.parse("2026-12-12T10:00:00Z");
    private static final AuditRecordDetails GRANTED = new AuditRecordDetails(
            UUID.fromString("1b2c3d4e-5f6a-4b7c-8d9e-0f1a2b3c4d5e"), AT, AT.plusMillis(300),
            "account.role-granted", "ACCOUNT", ADMIN, "account", BINAY.toString(),
            Map.of("role", "STORE_OPERATOR"), "203.0.113.7", "QuickCommerce-Admin/1.0");

    @Autowired
    private MockMvc mockMvc;
    @MockitoBean
    private AuditService auditService;

    @Test
    void searchShouldReturnRecordsAndNextCursor() throws Exception {
        AuditCursor next = new AuditCursor(AT, GRANTED.id());
        when(auditService.search(any())).thenReturn(new AuditRecordPage(List.of(GRANTED), next));

        mockMvc.perform(get(AdminAuditController.PATH)
                        .param("targetType", "account").param("targetId", BINAY.toString())
                        .param("action", "account.role-granted").param("actorId", ADMIN.toString())
                        .param("from", "2026-12-01T00:00:00Z").param("to", "2026-12-13T00:00:00Z")
                        .param("size", "1"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.records[0].id").value(GRANTED.id().toString()))
                .andExpect(jsonPath("$.records[0].action").value("account.role-granted"))
                .andExpect(jsonPath("$.records[0].actor.type").value("ACCOUNT"))
                .andExpect(jsonPath("$.records[0].actor.accountId").value(ADMIN.toString()))
                .andExpect(jsonPath("$.records[0].target.type").value("account"))
                .andExpect(jsonPath("$.records[0].target.id").value(BINAY.toString()))
                .andExpect(jsonPath("$.records[0].details.role").value("STORE_OPERATOR"))
                .andExpect(jsonPath("$.records[0].ipAddress").value("203.0.113.7"))
                .andExpect(jsonPath("$.nextCursor").value(next.encode()));

        ArgumentCaptor<AuditSearch> search = ArgumentCaptor.forClass(AuditSearch.class);
        verify(auditService).search(search.capture());
        assertThat(search.getValue()).isEqualTo(new AuditSearch(ADMIN, "account", BINAY.toString(),
                "account.role-granted", Instant.parse("2026-12-01T00:00:00Z"), Instant.parse("2026-12-13T00:00:00Z"),
                null, 1));
    }

    @Test
    void searchWithCursorShouldStartAfterIt() throws Exception {
        AuditCursor cursor = new AuditCursor(AT, GRANTED.id());
        when(auditService.search(any())).thenReturn(new AuditRecordPage(List.of(), null));

        mockMvc.perform(get(AdminAuditController.PATH).param("cursor", cursor.encode()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.records").isEmpty())
                .andExpect(jsonPath("$.nextCursor").doesNotExist());

        ArgumentCaptor<AuditSearch> search = ArgumentCaptor.forClass(AuditSearch.class);
        verify(auditService).search(search.capture());
        assertThat(search.getValue().after()).isEqualTo(cursor);
        assertThat(search.getValue().size()).isEqualTo(50);
    }

    @Test
    void searchWhenFiltersAreWrongShouldReturn400() throws Exception {
        mockMvc.perform(get(AdminAuditController.PATH).param("targetId", BINAY.toString()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("TARGET_TYPE_REQUIRED"));
        mockMvc.perform(get(AdminAuditController.PATH).param("from", "2026-12-13T00:00:00Z")
                        .param("to", "2026-12-13T00:00:00Z"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_TIME_RANGE"));
        mockMvc.perform(get(AdminAuditController.PATH).param("cursor", "not-a-cursor"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_CURSOR"));
        mockMvc.perform(get(AdminAuditController.PATH).param("action", "RoleGranted"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get(AdminAuditController.PATH).param("size", "201"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get(AdminAuditController.PATH).param("actorId", "not-a-uuid"))
                .andExpect(status().isBadRequest());
        verify(auditService, never()).search(any());
    }
}
