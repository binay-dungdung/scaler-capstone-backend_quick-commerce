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

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AuthApiTest extends ServerTestBase {

    private static final String PASSWORD = "long-enough";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void registerShouldAnswerSameWhetherOrNotEmailHasAccount() throws Exception {
        register("binay+api-taken@example.com", PASSWORD, "Binay").andExpect(status().isCreated());

        MvcResult taken = startRegistration("Binay+Api-Taken@Example.com", PASSWORD, "Binay")
                .andExpect(status().isAccepted()).andReturn();
        MvcResult fresh = startRegistration("binay+api-fresh@example.com", PASSWORD, "Binay")
                .andExpect(status().isAccepted()).andReturn();

        assertThat(taken.getResponse().getContentAsString()).isEmpty();
        assertThat(fresh.getResponse().getContentAsString()).isEmpty();
        assertThat(emailsSentTo("binay+api-taken@example.com")).extracting(EmailMessage::subject)
                .last().isEqualTo("You already have a Quick Commerce account");
        assertThat(emailsSentTo("binay+api-fresh@example.com")).extracting(EmailMessage::subject)
                .containsExactly("Confirm your email for Quick Commerce");
    }

    @Test
    void registerWhenFieldsAreInvalidShouldListThemWithoutEchoingPassword() throws Exception {
        startRegistration("not-an-email", "x".repeat(300), " ")
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[*].field").value(containsInAnyOrder(
                        "email", "password", "displayName")))
                .andExpect(content().string(not(containsString("xxxxxxxx"))));
    }

    @Test
    void registerWhenPasswordIsShortShouldReturnWeakPasswordAndSendNoEmail() throws Exception {
        startRegistration("binay+api-weak@example.com", "short", "Binay")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("WEAK_PASSWORD"));

        assertThat(emailsSentTo("binay+api-weak@example.com")).isEmpty();
    }

    @Test
    void loginWhenLinkNotOpenedShouldFail() throws Exception {
        String token = registrationToken("binay+api-pending@example.com", PASSWORD, "Binay");

        login("binay+api-pending@example.com", PASSWORD)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));

        confirmRegistration(token).andExpect(status().isCreated());
        login("binay+api-pending@example.com", PASSWORD).andExpect(status().isOk());
    }

    @Test
    void confirmRegistrationShouldReturnTokenPairAndNeverCache() throws Exception {
        register("binay+api-register@example.com", PASSWORD, "Binay")
                .andExpect(status().isCreated())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")))
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.accessTokenExpiresAt").isNotEmpty())
                .andExpect(jsonPath("$.refreshToken").isNotEmpty())
                .andExpect(jsonPath("$.refreshTokenExpiresAt").isNotEmpty());
    }

    @Test
    void registerWhenAskedAgainShouldReplacePasswordAndLink() throws Exception {
        String first = registrationToken("binay+api-again@example.com", "first-password", "Binay");
        String second = registrationToken("binay+api-again@example.com", "second-password", "Binay");

        confirmRegistration(first)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REGISTRATION_LINK"));
        confirmRegistration(second).andExpect(status().isCreated());

        login("binay+api-again@example.com", "first-password").andExpect(status().isUnauthorized());
        login("binay+api-again@example.com", "second-password").andExpect(status().isOk());
    }

    @Test
    void confirmRegistrationWhenLinkUsedShouldWorkOnlyOnce() throws Exception {
        String token = registrationToken("binay+api-once@example.com", PASSWORD, "Binay");
        confirmRegistration(token).andExpect(status().isCreated());

        confirmRegistration(token)
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("INVALID_REGISTRATION_LINK"));
    }

    @Test
    void confirmRegistrationWhenTokenIsMadeUpShouldReturnInvalidLink() throws Exception {
        confirmRegistration("made-up-token")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REGISTRATION_LINK"));
    }

    @Test
    void confirmRegistrationWhenTokenMissingShouldReturn400() throws Exception {
        confirmRegistration(" ")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[*].field").value(containsInAnyOrder("token")));
    }

    @Test
    void registerWhenBodyIsNotJsonShouldReturnMalformedRequest() throws Exception {
        mockMvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON).content("{not json"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
    }

    @Test
    void loginShouldReturnAccessTokenTheApiAccepts() throws Exception {
        register("binay+api-login@example.com", PASSWORD, "Binay").andExpect(status().isCreated());

        String accessToken = field(login("binay+api-login@example.com", PASSWORD)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andReturn(), "$.accessToken");

        assertAccepted("Bearer " + accessToken);
    }

    @Test
    void loginWhenPasswordWrongOrEmailUnknownShouldGiveSameAnswer() throws Exception {
        register("binay+api-wrong@example.com", PASSWORD, "Binay").andExpect(status().isCreated());

        String wrongPassword = login("binay+api-wrong@example.com", "not-the-password")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"))
                .andReturn().getResponse().getContentAsString();
        String unknownEmail = login("binay+api-nobody@example.com", "not-the-password")
                .andExpect(status().isUnauthorized())
                .andReturn().getResponse().getContentAsString();

        assertThat(unknownEmail).isEqualTo(wrongPassword);
    }

    @Test
    void loginWhenPasswordLongerThanBcryptAllowsShouldReturn401() throws Exception {
        register("binay+api-long@example.com", PASSWORD, "Binay").andExpect(status().isCreated());

        login("binay+api-long@example.com", "p".repeat(100))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
    }

    @Test
    void loginWhenAccountIsLockedShouldReturn403() throws Exception {
        register("binay+api-locked@example.com", PASSWORD, "Binay").andExpect(status().isCreated());
        jdbc.update("UPDATE identity.accounts SET status = 'LOCKED' WHERE email = ?", "binay+api-locked@example.com");

        login("binay+api-locked@example.com", PASSWORD)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCOUNT_LOCKED"));
    }

    @Test
    void refreshShouldGiveNewPairAndWhenOldTokenReusedShouldEndSession() throws Exception {
        MvcResult registered = register("binay+api-refresh@example.com", PASSWORD, "Binay")
                .andExpect(status().isCreated()).andReturn();
        String firstRefreshToken = field(registered, "$.refreshToken");

        MvcResult refreshed = refresh(firstRefreshToken).andExpect(status().isOk()).andReturn();
        String secondRefreshToken = field(refreshed, "$.refreshToken");
        String secondAccessToken = field(refreshed, "$.accessToken");
        assertThat(secondRefreshToken).isNotEqualTo(firstRefreshToken);

        refresh(firstRefreshToken)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_REFRESH_TOKEN"));
        refresh(secondRefreshToken).andExpect(status().isUnauthorized());
        assertRejected("Bearer " + secondAccessToken);
    }

    @Test
    void refreshWhenTokenIsUnknownShouldReturn401() throws Exception {
        refresh("made-up-token")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_REFRESH_TOKEN"));
    }

    @Test
    void logoutShouldEndOnlyCallersSession() throws Exception {
        register("binay+api-logout@example.com", PASSWORD, "Binay").andExpect(status().isCreated());
        MvcResult phone = login("binay+api-logout@example.com", PASSWORD).andReturn();
        MvcResult laptop = login("binay+api-logout@example.com", PASSWORD).andReturn();

        mockMvc.perform(post("/api/v1/auth/logout").header(HttpHeaders.AUTHORIZATION, bearer(phone)))
                .andExpect(status().isNoContent());

        assertRejected(bearer(phone));
        refresh(field(phone, "$.refreshToken")).andExpect(status().isUnauthorized());
        assertAccepted(bearer(laptop));
    }

    @Test
    void logoutAllShouldEndEverySessionOfAccount() throws Exception {
        register("binay+api-logout-all@example.com", PASSWORD, "Binay").andExpect(status().isCreated());
        MvcResult phone = login("binay+api-logout-all@example.com", PASSWORD).andReturn();
        MvcResult laptop = login("binay+api-logout-all@example.com", PASSWORD).andReturn();

        mockMvc.perform(post("/api/v1/auth/logout-all").header(HttpHeaders.AUTHORIZATION, bearer(phone)))
                .andExpect(status().isNoContent());

        assertRejected(bearer(phone));
        assertRejected(bearer(laptop));
        refresh(field(laptop, "$.refreshToken")).andExpect(status().isUnauthorized());
    }

    @Test
    void loginWhenEleventhDeviceShouldEndLeastRecentlyUsedSession() throws Exception {
        String email = "binay+api-cap@example.com";
        MvcResult phone = register(email, PASSWORD, "Binay").andExpect(status().isCreated()).andReturn();
        MvcResult laptop = login(email, PASSWORD).andExpect(status().isOk()).andReturn();
        MvcResult phoneRefreshed = refresh(field(phone, "$.refreshToken")).andExpect(status().isOk()).andReturn();
        for (int device = 3; device <= 11; device++) {
            login(email, PASSWORD).andExpect(status().isOk());
        }

        assertRejected(bearer(laptop));
        refresh(field(laptop, "$.refreshToken")).andExpect(status().isUnauthorized());
        assertAccepted(bearer(phoneRefreshed));
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM identity.sessions s JOIN identity.accounts a ON a.id = s.account_id
                WHERE a.email = ? AND s.revoked_at IS NULL""", Integer.class, email)).isEqualTo(10);
    }

    @Test
    void logoutWhenNoAccessTokenShouldReturn401() throws Exception {
        mockMvc.perform(post("/api/v1/auth/logout"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"));
        mockMvc.perform(post("/api/v1/auth/logout-all"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void authPathsWhenNotPostShouldNeedToken() throws Exception {
        mockMvc.perform(get("/api/v1/auth/login"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void confirmRegistrationShouldRecordClientUserAgentAndAddress() throws Exception {
        String token = registrationToken("binay+api-device@example.com", PASSWORD, "Binay");

        mockMvc.perform(post("/api/v1/auth/register/confirm")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header(HttpHeaders.USER_AGENT, "QuickCommerce-Android/1.0")
                        .with(request -> {
                            request.setRemoteAddr("203.0.113.7");
                            return request;
                        })
                        .content(confirmRegistrationJson(token)))
                .andExpect(status().isCreated());

        assertThat(jdbc.queryForMap("""
                SELECT s.user_agent, s.ip_address FROM identity.sessions s
                JOIN identity.accounts a ON a.id = s.account_id WHERE a.email = ?""", "binay+api-device@example.com"))
                .containsEntry("user_agent", "QuickCommerce-Android/1.0")
                .containsEntry("ip_address", "203.0.113.7");
    }

    private ResultActions login(String email, String password) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"email": "%s", "password": "%s"}""".formatted(email, password)));
    }

    private ResultActions refresh(String refreshToken) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/refresh")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"refreshToken": "%s"}""".formatted(refreshToken)));
    }

    /**
     * Calls /actuator/metrics, which needs an access token and is for platform admins only. A customer's token that is
     * accepted gets 403 there, so 403 shows the token was accepted, and 401 shows it was not.
     */
    private void assertAccepted(String authorization) throws Exception {
        mockMvc.perform(get("/actuator/metrics").header(HttpHeaders.AUTHORIZATION, authorization))
                .andExpect(status().isForbidden());
    }

    private void assertRejected(String authorization) throws Exception {
        mockMvc.perform(get("/actuator/metrics").header(HttpHeaders.AUTHORIZATION, authorization))
                .andExpect(status().isUnauthorized());
    }

    private static String bearer(MvcResult tokens) throws Exception {
        return "Bearer " + field(tokens, "$.accessToken");
    }

    private static String field(MvcResult result, String path) throws Exception {
        return JsonPath.read(result.getResponse().getContentAsString(), path);
    }
}