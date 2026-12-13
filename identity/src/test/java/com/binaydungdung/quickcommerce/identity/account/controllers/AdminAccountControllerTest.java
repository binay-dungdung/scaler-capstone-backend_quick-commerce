package com.binaydungdung.quickcommerce.identity.account.controllers;

import com.binaydungdung.quickcommerce.identity.api.account.AccountDeletionFailure;
import com.binaydungdung.quickcommerce.identity.api.account.AccountDeletionService;
import com.binaydungdung.quickcommerce.identity.api.account.AccountDetails;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.identity.api.account.AccountService;
import com.binaydungdung.quickcommerce.identity.api.account.ChangeRoleCommand;
import com.binaydungdung.quickcommerce.identity.api.account.Role;
import com.binaydungdung.quickcommerce.identity.api.account.RoleChangeDetails;
import com.binaydungdung.quickcommerce.identity.api.account.RoleChangeFailure;
import com.binaydungdung.quickcommerce.identity.api.account.RoleChangeKind;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.security.Principal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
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

/** Request mapping and the JSON shape. The platform admin role is checked by the server's security rules. */
@WebMvcTest(AdminAccountController.class)
@AutoConfigureMockMvc(addFilters = false)
class AdminAccountControllerTest {

    private static final AccountId ADMIN = new AccountId(UUID.fromString("4c2f8d61-0b6e-4a8e-9a57-2f0d3c8b1e01"));
    private static final Principal CALLER = ADMIN.value()::toString;
    private static final AccountId BINAY = new AccountId(UUID.fromString("0f3c9a52-7d1e-4b6a-8c2f-5e9d1a7b3c40"));
    private static final Instant CREATED_AT = Instant.parse("2026-12-01T10:00:00Z");

    @Autowired
    private MockMvc mockMvc;
    @MockitoBean
    private AccountService accountService;
    @MockitoBean
    private AccountDeletionService accountDeletionService;

    @Test
    void getAccountShouldReturnRolesSortedWithoutSecrets() throws Exception {
        when(accountService.findAccountByEmail("binay@example.com"))
                .thenReturn(Optional.of(binay(Role.STORE_OPERATOR, Role.CUSTOMER)));

        mockMvc.perform(get("/api/v1/admin/accounts").param("email", "binay@example.com"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.id").value(BINAY.value().toString()))
                .andExpect(jsonPath("$.email").value("binay@example.com"))
                .andExpect(jsonPath("$.displayName").value("Binay"))
                .andExpect(jsonPath("$.roles[0]").value("CUSTOMER"))
                .andExpect(jsonPath("$.roles[1]").value("STORE_OPERATOR"))
                .andExpect(jsonPath("$.locked").value(false))
                .andExpect(jsonPath("$.createdAt").value("2026-12-01T10:00:00Z"));
    }

    @Test
    void getAccountWhenUnknownShouldReturn404() throws Exception {
        when(accountService.findAccount(any())).thenReturn(Optional.empty());
        when(accountService.findAccountByEmail(any())).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/v1/admin/accounts/{id}", UUID.randomUUID()))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("ACCOUNT_NOT_FOUND"));
        mockMvc.perform(get("/api/v1/admin/accounts").param("email", "nobody@example.com"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ACCOUNT_NOT_FOUND"));
    }

    @Test
    void grantRoleShouldRecordCallingAdmin() throws Exception {
        when(accountService.grantRole(any())).thenReturn(Result.success(binay(Role.CUSTOMER, Role.RIDER)));

        mockMvc.perform(put("/api/v1/admin/accounts/{id}/roles/RIDER", BINAY.value()).principal(CALLER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.roles[1]").value("RIDER"));

        verify(accountService).grantRole(new ChangeRoleCommand(BINAY, Role.RIDER, ADMIN));
    }

    @Test
    void revokeRoleShouldRecordCallingAdminAndReturnEachRefusalsCode() throws Exception {
        when(accountService.revokeRole(any())).thenReturn(Result.success(binay(Role.CUSTOMER)));
        mockMvc.perform(delete("/api/v1/admin/accounts/{id}/roles/RIDER", BINAY.value()).principal(CALLER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.roles.length()").value(1));
        verify(accountService).revokeRole(new ChangeRoleCommand(BINAY, Role.RIDER, ADMIN));

        when(accountService.revokeRole(any()))
                .thenReturn(Result.failure(new RoleChangeFailure.CannotRevokeOwnAdminRole(ADMIN)));
        mockMvc.perform(delete("/api/v1/admin/accounts/{id}/roles/PLATFORM_ADMIN", ADMIN.value()).principal(CALLER))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CANNOT_REVOKE_OWN_ADMIN_ROLE"));

        when(accountService.revokeRole(any())).thenReturn(Result.failure(new RoleChangeFailure.AccountNotFound(BINAY)));
        mockMvc.perform(delete("/api/v1/admin/accounts/{id}/roles/RIDER", BINAY.value()).principal(CALLER))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ACCOUNT_NOT_FOUND"));
    }

    @Test
    void grantRoleWhenRoleIsUnknownShouldReturn400BeforeService() throws Exception {
        mockMvc.perform(put("/api/v1/admin/accounts/{id}/roles/SUPER_USER", BINAY.value()).principal(CALLER))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(accountService);
    }

    @Test
    void listRoleChangesShouldReturnNewestFirst() throws Exception {
        Instant granted = Instant.parse("2026-12-01T10:00:00Z");
        Instant revoked = Instant.parse("2026-12-02T10:00:00Z");
        when(accountService.listRoleChanges(BINAY, AdminAccountController.ROLE_HISTORY_LIMIT)).thenReturn(List.of(
                new RoleChangeDetails(Role.RIDER, RoleChangeKind.REVOKED, ADMIN, revoked),
                new RoleChangeDetails(Role.RIDER, RoleChangeKind.GRANTED, ADMIN, granted)));

        mockMvc.perform(get("/api/v1/admin/accounts/{id}/role-changes", BINAY.value()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].role").value("RIDER"))
                .andExpect(jsonPath("$[0].change").value("REVOKED"))
                .andExpect(jsonPath("$[0].changedBy").value(ADMIN.value().toString()))
                .andExpect(jsonPath("$[1].change").value("GRANTED"));
    }

    @Test
    void deleteAccountShouldReturnEmptiedAccountAndNameCallerAsDeleter() throws Exception {
        when(accountDeletionService.deleteAccount(BINAY, ADMIN)).thenReturn(Result.success(new AccountDetails(BINAY,
                null, "Deleted account", null, Set.of(), false, true, CREATED_AT)));

        mockMvc.perform(delete("/api/v1/admin/accounts/{id}", BINAY.value()).principal(CALLER))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(BINAY.value().toString()))
                .andExpect(jsonPath("$.email").doesNotExist())
                .andExpect(jsonPath("$.displayName").value("Deleted account"))
                .andExpect(jsonPath("$.roles").isEmpty())
                .andExpect(jsonPath("$.deleted").value(true));
    }

    @Test
    void deleteAccountWhenRefusedShouldReturn404Or409() throws Exception {
        AccountId unknown = AccountId.newId();
        when(accountDeletionService.deleteAccount(unknown, ADMIN))
                .thenReturn(Result.failure(new AccountDeletionFailure.AccountNotFound(unknown)));
        when(accountDeletionService.deleteAccount(BINAY, ADMIN))
                .thenReturn(Result.failure(new AccountDeletionFailure.PlatformAdmin(BINAY)));

        mockMvc.perform(delete("/api/v1/admin/accounts/{id}", unknown.value()).principal(CALLER))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ACCOUNT_NOT_FOUND"));
        mockMvc.perform(delete("/api/v1/admin/accounts/{id}", BINAY.value()).principal(CALLER))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CANNOT_DELETE_PLATFORM_ADMIN"));
    }

    private static AccountDetails binay(Role... roles) {
        return new AccountDetails(BINAY, "binay@example.com", "Binay", null, Set.of(roles), false, false,
                CREATED_AT);
    }
}
