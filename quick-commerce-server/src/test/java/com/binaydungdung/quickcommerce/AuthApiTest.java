package com.binaydungdung.quickcommerce;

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
    void registerReturnsATokenPairThatIsNeverCached() throws Exception {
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
    void registerWithBadFieldsListsEveryFieldAndNeverEchoesThePassword() throws Exception {
        register("not-an-email", "x".repeat(300), " ")
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors[*].field").value(containsInAnyOrder(
                        "displayName", "email", "password")))
                .andExpect(content().string(not(containsString("xxxxxxxx"))));
    }

    @Test
    void registerWithAShortPasswordIsAWeakPassword() throws Exception {
        register("binay+api-weak@example.com", "short", "Binay")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("WEAK_PASSWORD"));
    }

    @Test
    void registeringTheSameEmailTwiceIsAConflictWhateverTheCase() throws Exception {
        register("binay+api-twice@example.com", PASSWORD, "Binay").andExpect(status().isCreated());

        register("Binay+Api-Twice@Example.com", PASSWORD, "Binay")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EMAIL_ALREADY_REGISTERED"));
    }

    @Test
    void aBodyThatIsNotJsonIsAMalformedRequest() throws Exception {
        mockMvc.perform(post("/api/v1/auth/register").contentType(MediaType.APPLICATION_JSON).content("{not json"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("MALFORMED_REQUEST"));
    }

    @Test
    void loginReturnsAnAccessTokenThatTheApiAccepts() throws Exception {
        register("binay+api-login@example.com", PASSWORD, "Binay").andExpect(status().isCreated());

        String accessToken = field(login("binay+api-login@example.com", PASSWORD)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andReturn(), "$.accessToken");

        mockMvc.perform(get("/actuator/metrics").header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
                .andExpect(status().isOk());
    }

    @Test
    void wrongPasswordAndUnknownEmailGetTheSameAnswer() throws Exception {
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
    void aPasswordLongerThanBcryptAllowsIsJustWrongNotAServerError() throws Exception {
        register("binay+api-long@example.com", PASSWORD, "Binay").andExpect(status().isCreated());

        login("binay+api-long@example.com", "p".repeat(100))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
    }

    @Test
    void aLockedAccountCannotLogIn() throws Exception {
        register("binay+api-locked@example.com", PASSWORD, "Binay").andExpect(status().isCreated());
        jdbc.update("UPDATE identity.accounts SET status = 'LOCKED' WHERE email = ?", "binay+api-locked@example.com");

        login("binay+api-locked@example.com", PASSWORD)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCOUNT_LOCKED"));
    }

    @Test
    void refreshGivesANewPairAndReusingTheOldTokenEndsTheSession() throws Exception {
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
        mockMvc.perform(get("/actuator/metrics").header(HttpHeaders.AUTHORIZATION, "Bearer " + secondAccessToken))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void anUnknownRefreshTokenIsRejected() throws Exception {
        refresh("made-up-token")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_REFRESH_TOKEN"));
    }

    @Test
    void logoutEndsOnlyTheCallersSession() throws Exception {
        register("binay+api-logout@example.com", PASSWORD, "Binay").andExpect(status().isCreated());
        MvcResult phone = login("binay+api-logout@example.com", PASSWORD).andReturn();
        MvcResult laptop = login("binay+api-logout@example.com", PASSWORD).andReturn();

        mockMvc.perform(post("/api/v1/auth/logout").header(HttpHeaders.AUTHORIZATION, bearer(phone)))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/actuator/metrics").header(HttpHeaders.AUTHORIZATION, bearer(phone)))
                .andExpect(status().isUnauthorized());
        refresh(field(phone, "$.refreshToken")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/actuator/metrics").header(HttpHeaders.AUTHORIZATION, bearer(laptop)))
                .andExpect(status().isOk());
    }

    @Test
    void logoutAllEndsEverySessionOfTheAccount() throws Exception {
        register("binay+api-logout-all@example.com", PASSWORD, "Binay").andExpect(status().isCreated());
        MvcResult phone = login("binay+api-logout-all@example.com", PASSWORD).andReturn();
        MvcResult laptop = login("binay+api-logout-all@example.com", PASSWORD).andReturn();

        mockMvc.perform(post("/api/v1/auth/logout-all").header(HttpHeaders.AUTHORIZATION, bearer(phone)))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/actuator/metrics").header(HttpHeaders.AUTHORIZATION, bearer(phone)))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/actuator/metrics").header(HttpHeaders.AUTHORIZATION, bearer(laptop)))
                .andExpect(status().isUnauthorized());
        refresh(field(laptop, "$.refreshToken")).andExpect(status().isUnauthorized());
    }

    @Test
    void theEleventhDeviceLogsOutTheDeviceUsedLeastRecently() throws Exception {
        String email = "binay+api-cap@example.com";
        MvcResult phone = register(email, PASSWORD, "Binay").andExpect(status().isCreated()).andReturn();
        MvcResult laptop = login(email, PASSWORD).andExpect(status().isOk()).andReturn();
        MvcResult phoneRefreshed = refresh(field(phone, "$.refreshToken")).andExpect(status().isOk()).andReturn();
        for (int device = 3; device <= 11; device++) {
            login(email, PASSWORD).andExpect(status().isOk());
        }

        mockMvc.perform(get("/actuator/metrics").header(HttpHeaders.AUTHORIZATION, bearer(laptop)))
                .andExpect(status().isUnauthorized());
        refresh(field(laptop, "$.refreshToken")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/actuator/metrics").header(HttpHeaders.AUTHORIZATION, bearer(phoneRefreshed)))
                .andExpect(status().isOk());
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM identity.sessions s JOIN identity.accounts a ON a.id = s.account_id
                WHERE a.email = ? AND s.revoked_at IS NULL""", Integer.class, email)).isEqualTo(10);
    }

    @Test
    void logoutNeedsAnAccessToken() throws Exception {
        mockMvc.perform(post("/api/v1/auth/logout"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"));
        mockMvc.perform(post("/api/v1/auth/logout-all"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void onlyPostIsOpenOnThePublicAuthPaths() throws Exception {
        mockMvc.perform(get("/api/v1/auth/login"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void theSessionRemembersTheClientsUserAgentAndAddress() throws Exception {
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .header(HttpHeaders.USER_AGENT, "QuickCommerce-Android/1.0")
                        .with(request -> {
                            request.setRemoteAddr("203.0.113.7");
                            return request;
                        })
                        .content(registerJson("binay+api-device@example.com", PASSWORD, "Binay")))
                .andExpect(status().isCreated());

        assertThat(jdbc.queryForMap("""
                SELECT s.user_agent, s.ip_address FROM identity.sessions s
                JOIN identity.accounts a ON a.id = s.account_id WHERE a.email = ?""", "binay+api-device@example.com"))
                .containsEntry("user_agent", "QuickCommerce-Android/1.0")
                .containsEntry("ip_address", "203.0.113.7");
    }

    private ResultActions register(String email, String password, String displayName) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(registerJson(email, password, displayName)));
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

    private static String registerJson(String email, String password, String displayName) {
        return """
                {"email": "%s", "password": "%s", "displayName": "%s"}""".formatted(email, password, displayName);
    }

    private static String bearer(MvcResult tokens) throws Exception {
        return "Bearer " + field(tokens, "$.accessToken");
    }

    private static String field(MvcResult result, String path) throws Exception {
        return JsonPath.read(result.getResponse().getContentAsString(), path);
    }
}