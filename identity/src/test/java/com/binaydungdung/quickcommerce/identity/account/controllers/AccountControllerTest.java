package com.binaydungdung.quickcommerce.identity.account.controllers;

import com.binaydungdung.quickcommerce.identity.api.account.AccountDetails;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.identity.api.account.AccountService;
import com.binaydungdung.quickcommerce.identity.api.account.Role;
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
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Request mapping and the JSON shape; the caller is the principal the access token would set. */
@WebMvcTest(AccountController.class)
@AutoConfigureMockMvc(addFilters = false)
class AccountControllerTest {

    private static final AccountId BINAY = new AccountId(UUID.fromString("0f3c9a52-7d1e-4b6a-8c2f-5e9d1a7b3c40"));
    private static final Principal CALLER = BINAY.value()::toString;

    @Autowired
    private MockMvc mockMvc;
    @MockitoBean
    private AccountService accountService;

    @Test
    void getMyAccountShouldReturnAccountWithRolesSorted() throws Exception {
        when(accountService.findAccount(BINAY)).thenReturn(Optional.of(new AccountDetails(BINAY, "binay@example.com",
                "Binay", "+919876543210", Set.of(Role.STORE_OPERATOR, Role.CUSTOMER), false,
                Instant.parse("2026-12-01T10:00:00Z"))));

        mockMvc.perform(get("/api/v1/accounts/me").principal(CALLER))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.id").value(BINAY.value().toString()))
                .andExpect(jsonPath("$.email").value("binay@example.com"))
                .andExpect(jsonPath("$.displayName").value("Binay"))
                .andExpect(jsonPath("$.mobileNumber").value("+919876543210"))
                .andExpect(jsonPath("$.roles.length()").value(2))
                .andExpect(jsonPath("$.roles[0]").value("CUSTOMER"))
                .andExpect(jsonPath("$.roles[1]").value("STORE_OPERATOR"))
                .andExpect(jsonPath("$.createdAt").value("2026-12-01T10:00:00Z"))
                .andExpect(jsonPath("$.locked").doesNotExist())
                .andExpect(jsonPath("$.passwordHash").doesNotExist());
    }

    @Test
    void getMyAccountWhenAccountDeletedShouldReturn404() throws Exception {
        when(accountService.findAccount(BINAY)).thenReturn(Optional.empty());

        mockMvc.perform(get("/api/v1/accounts/me").principal(CALLER))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("ACCOUNT_NOT_FOUND"));
    }
}
