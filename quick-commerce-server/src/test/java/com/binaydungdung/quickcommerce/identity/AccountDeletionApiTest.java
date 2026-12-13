package com.binaydungdung.quickcommerce.identity;

import com.binaydungdung.quickcommerce.notification.api.EmailMessage;
import com.binaydungdung.quickcommerce.support.ServerTestBase;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import java.util.UUID;

import static com.binaydungdung.quickcommerce.messaging.testing.Eventually.eventually;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Deleting an account through the whole app with real access tokens: the account registers like a person, deletes
 * itself, and is then gone everywhere a person could see it, while the audit log keeps who deleted it.
 */
class AccountDeletionApiTest extends ServerTestBase {

    private static final String PASSWORD = "long-enough";
    private static final String ADMIN_ID = "4c2f8d61-0b6e-4a8e-9a57-2f0d3c8b1e01";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void deleteMyAccountShouldEndEveryTokenAndForgetEmail() throws Exception {
        String email = "binay+delete-me@example.com";
        MvcResult registered = register(email, PASSWORD, "Binay").andExpect(status().isCreated()).andReturn();
        String account = accountIdOf(email);
        String token = bearer(registered);
        String refreshToken = JsonPath.read(registered.getResponse().getContentAsString(), "$.refreshToken");

        mockMvc.perform(delete("/api/v1/accounts/me").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/api/v1/accounts/me").header(HttpHeaders.AUTHORIZATION, token))
                .andExpect(status().isUnauthorized());
        refresh(refreshToken).andExpect(status().isUnauthorized());
        login(email).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
        mockMvc.perform(get("/api/v1/admin/accounts/{id}", account).with(PLATFORM_ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.deleted").value(true))
                .andExpect(jsonPath("$.email").doesNotExist())
                .andExpect(jsonPath("$.displayName").value("Deleted account"))
                .andExpect(jsonPath("$.roles").isEmpty());
        assertThat(emailsSentTo(email)).extracting(EmailMessage::subject)
                .contains("Your Quick Commerce account was deleted");
        eventually(() -> mockMvc.perform(get("/api/v1/admin/audit-records").with(PLATFORM_ADMIN)
                        .param("targetType", "account").param("targetId", account)
                        .param("action", "account.deleted"))
                .andExpect(jsonPath("$.records.length()").value(1))
                .andExpect(jsonPath("$.records[0].actor.accountId").value(account)));
    }

    @Test
    void deleteMyAccountShouldLetEmailRegisterAgainAsNewAccount() throws Exception {
        String email = "binay+come-back@example.com";
        MvcResult registered = register(email, PASSWORD, "Binay").andExpect(status().isCreated()).andReturn();
        String first = accountIdOf(email);
        mockMvc.perform(delete("/api/v1/accounts/me").header(HttpHeaders.AUTHORIZATION, bearer(registered)))
                .andExpect(status().isNoContent());

        register(email, PASSWORD, "Binay").andExpect(status().isCreated());

        assertThat(accountIdOf(email)).isNotEqualTo(first);
    }

    @Test
    void deleteMyAccountWhenLoginIsOldShouldReturn403() throws Exception {
        MvcResult registered = register("binay+old-login@example.com", PASSWORD, "Binay")
                .andExpect(status().isCreated()).andReturn();
        String account = accountIdOf("binay+old-login@example.com");
        jdbc.update("UPDATE identity.sessions SET created_at = created_at - INTERVAL '11 minutes' "
                + "WHERE account_id = ?", UUID.fromString(account));

        mockMvc.perform(delete("/api/v1/accounts/me").header(HttpHeaders.AUTHORIZATION, bearer(registered)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("RECENT_LOGIN_REQUIRED"));

        String fresh = bearer(login("binay+old-login@example.com").andExpect(status().isOk()).andReturn());
        mockMvc.perform(delete("/api/v1/accounts/me").header(HttpHeaders.AUTHORIZATION, fresh))
                .andExpect(status().isNoContent());
    }

    @Test
    void deleteAccountWhenPlatformAdminShouldDeleteWithoutFreshLogin() throws Exception {
        register("binay+support-request@example.com", PASSWORD, "Binay").andExpect(status().isCreated());
        String account = accountIdOf("binay+support-request@example.com");

        mockMvc.perform(delete("/api/v1/admin/accounts/{id}", account).with(PLATFORM_ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.deleted").value(true))
                .andExpect(jsonPath("$.roles").isEmpty());
        mockMvc.perform(delete("/api/v1/admin/accounts/{id}", account).with(PLATFORM_ADMIN))
                .andExpect(status().isOk());
        mockMvc.perform(delete("/api/v1/admin/accounts/{id}", UUID.randomUUID()).with(PLATFORM_ADMIN))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ACCOUNT_NOT_FOUND"));
        eventually(() -> mockMvc.perform(get("/api/v1/admin/audit-records").with(PLATFORM_ADMIN)
                        .param("targetType", "account").param("targetId", account)
                        .param("action", "account.deleted"))
                .andExpect(jsonPath("$.records.length()").value(1))
                .andExpect(jsonPath("$.records[0].actor.accountId").value(ADMIN_ID)));
    }

    @Test
    void deleteAccountWhenNotPlatformAdminShouldReturn403() throws Exception {
        mockMvc.perform(delete("/api/v1/admin/accounts/{id}", UUID.randomUUID())
                        .with(user(UUID.randomUUID().toString()).roles("CUSTOMER")))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/v1/accounts/me")).andExpect(status().isUnauthorized());
    }

    private ResultActions login(String email) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"email": "%s", "password": "%s"}""".formatted(email, PASSWORD)));
    }

    private ResultActions refresh(String refreshToken) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/refresh")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"refreshToken": "%s"}""".formatted(refreshToken)));
    }

    private String accountIdOf(String email) throws Exception {
        MvcResult found = mockMvc.perform(get("/api/v1/admin/accounts").with(PLATFORM_ADMIN).param("email", email))
                .andExpect(status().isOk())
                .andReturn();
        return JsonPath.read(found.getResponse().getContentAsString(), "$.id");
    }

    private static String bearer(MvcResult tokens) throws Exception {
        return "Bearer " + JsonPath.read(tokens.getResponse().getContentAsString(), "$.accessToken");
    }
}
