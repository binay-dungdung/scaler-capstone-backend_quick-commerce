package com.binaydungdung.quickcommerce.identity.account.controllers;

import com.binaydungdung.quickcommerce.identity.api.account.AccountDeletionBlocker;
import com.binaydungdung.quickcommerce.identity.api.account.AccountDeletionFailure;
import com.binaydungdung.quickcommerce.identity.api.account.AccountDeletionService;
import com.binaydungdung.quickcommerce.identity.api.account.AccountDetails;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.identity.api.account.AccountService;
import com.binaydungdung.quickcommerce.identity.api.account.Role;
import com.binaydungdung.quickcommerce.identity.api.login.SessionId;
import com.binaydungdung.quickcommerce.identity.token.services.AccessTokenClaims;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.security.Principal;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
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
    private static final SessionId SESSION = new SessionId(UUID.fromString("7a1b2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d"));
    private static final Principal CALLER = BINAY.value()::toString;

    @Autowired
    private MockMvc mockMvc;
    @MockitoBean
    private AccountService accountService;
    @MockitoBean
    private AccountDeletionService accountDeletionService;

    @Test
    void getMyAccountShouldReturnAccountWithRolesSorted() throws Exception {
        when(accountService.findAccount(BINAY)).thenReturn(Optional.of(new AccountDetails(BINAY, "binay@example.com",
                "Binay", "+919876543210", Set.of(Role.STORE_OPERATOR, Role.CUSTOMER), false, false,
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

    @Test
    void deleteMyAccountShouldDeleteWithSessionFromAccessTokenAndReturn204() throws Exception {
        when(accountDeletionService.deleteOwnAccount(BINAY, SESSION)).thenReturn(Result.success(new AccountDetails(
                BINAY, null, "Deleted account", null, Set.of(), false, true, Instant.parse("2026-12-01T10:00:00Z"))));

        mockMvc.perform(delete("/api/v1/accounts/me").principal(token()))
                .andExpect(status().isNoContent());
    }

    @Test
    void deleteMyAccountWhenLoginIsOldShouldReturn403() throws Exception {
        when(accountDeletionService.deleteOwnAccount(BINAY, SESSION)).thenReturn(Result.failure(
                new AccountDeletionFailure.RecentLoginRequired(Duration.ofMinutes(10))));

        mockMvc.perform(delete("/api/v1/accounts/me").principal(token()))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("RECENT_LOGIN_REQUIRED"))
                .andExpect(jsonPath("$.detail").value("Log in again, then delete the account within 10 minutes"));
    }

    @Test
    void deleteMyAccountWhenRefusedShouldReturn409WithCode() throws Exception {
        when(accountDeletionService.deleteOwnAccount(BINAY, SESSION)).thenReturn(Result.failure(
                new AccountDeletionFailure.Blocked(new AccountDeletionBlocker("ACCOUNT_HAS_OPEN_ORDERS",
                        "Wait for your open orders"))));

        mockMvc.perform(delete("/api/v1/accounts/me").principal(token()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ACCOUNT_HAS_OPEN_ORDERS"))
                .andExpect(jsonPath("$.detail").value("Wait for your open orders"));
    }

    @Test
    void deleteMyAccountWhenPlatformAdminShouldReturn409() throws Exception {
        when(accountDeletionService.deleteOwnAccount(BINAY, SESSION)).thenReturn(Result.failure(
                new AccountDeletionFailure.PlatformAdmin(BINAY)));

        mockMvc.perform(delete("/api/v1/accounts/me").principal(token()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CANNOT_DELETE_PLATFORM_ADMIN"));
    }

    private static JwtAuthenticationToken token() {
        Jwt jwt = Jwt.withTokenValue("access-token")
                .header("alg", "RS256")
                .subject(BINAY.value().toString())
                .claim(AccessTokenClaims.SESSION_ID, SESSION.value().toString())
                .build();
        return new JwtAuthenticationToken(jwt);
    }
}
