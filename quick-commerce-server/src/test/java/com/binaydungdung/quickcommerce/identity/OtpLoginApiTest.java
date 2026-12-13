package com.binaydungdung.quickcommerce.identity;

import com.binaydungdung.quickcommerce.notification.api.EmailMessage;
import com.binaydungdung.quickcommerce.notification.testing.RecordingSmsSender;
import com.binaydungdung.quickcommerce.shared.domain.phone.MobileNumber;
import com.binaydungdung.quickcommerce.support.ServerTestBase;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Signs up with an SMS code, and adds a number to a signed-in account and logs in with it, through the real security
 * rules. Every request
 * comes from 127.0.0.1 and counts against the real per-IP and per-number code limits, so each test uses its own
 * number.
 */
class OtpLoginApiTest extends ServerTestBase {

    private static final String PASSWORD = "long-enough";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private RecordingSmsSender sms;

    @Test
    void loginWithCodeWhenNumberAddedShouldLogIn() throws Exception {
        String email = "binay+api-otp@example.com";
        MobileNumber number = new MobileNumber("+919800000001");
        String accessToken = registerAndGetAccessToken(email);

        addNumber(accessToken, number)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.mobileNumber").value(number.value()));
        mockMvc.perform(get("/api/v1/accounts/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
                .andExpect(jsonPath("$.mobileNumber").value(number.value()));

        sendLoginCode(number)
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.expiresInSeconds").value(300))
                .andExpect(jsonPath("$.askAgainAfterSeconds").value(30));
        String otpAccessToken = JsonPath.read(loginWithCode(number, sms.codeNumber(2, number), null)
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.accessToken");

        mockMvc.perform(get("/api/v1/accounts/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + otpAccessToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(email));
        assertThat(emailsSentTo(email)).extracting(EmailMessage::subject)
                .contains("A mobile number was added to your Quick Commerce account");
    }

    @Test
    void loginWithCodeWhenNewNumberShouldSignUpWithDisplayName() throws Exception {
        MobileNumber number = new MobileNumber("+919800000002");

        sendLoginCode(number)
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.expiresInSeconds").value(300));
        String code = sms.firstCode(number);
        String wrong = code.equals("000000") ? "111111" : "000000";
        loginWithCode(number, wrong, null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_CODE"));
        loginWithCode(number, code, null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("DISPLAY_NAME_REQUIRED"));
        String accessToken = JsonPath.read(loginWithCode(number, code, "Binay")
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.accessToken");

        mockMvc.perform(get("/api/v1/accounts/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.email").value(nullValue()))
                .andExpect(jsonPath("$.displayName").value("Binay"))
                .andExpect(jsonPath("$.mobileNumber").value(number.value()))
                .andExpect(jsonPath("$.roles[0]").value("CUSTOMER"));
        mockMvc.perform(delete("/api/v1/accounts/me/mobile-number")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("MOBILE_NUMBER_NEEDED_TO_LOG_IN"));
    }

    @Test
    void sendCodeWhenCountryNotAllowedShouldSendNothing() throws Exception {
        MobileNumber foreign = new MobileNumber("+14155550123");

        sendLoginCode(foreign)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COUNTRY_NOT_SUPPORTED"));
        assertThat(sms.countAfterAWhile(foreign)).isZero();
    }

    @Test
    void mobileNumberEndpointsWhenNoAccessTokenShouldReturn401() throws Exception {
        mockMvc.perform(post("/api/v1/accounts/me/mobile-number/code").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"mobileNumber": "+919800000003"}"""))
                .andExpect(status().isUnauthorized())
                .andExpect(header().exists(HttpHeaders.WWW_AUTHENTICATE));
        mockMvc.perform(delete("/api/v1/accounts/me/mobile-number"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void loginWithCodeWhenNumberRemovedShouldNotLogInToAccount() throws Exception {
        MobileNumber number = new MobileNumber("+919800000004");
        String accessToken = registerAndGetAccessToken("binay+api-otp-remove@example.com");
        addNumber(accessToken, number).andExpect(status().isOk());

        mockMvc.perform(delete("/api/v1/accounts/me/mobile-number")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
                .andExpect(status().isNoContent());

        sendLoginCode(number).andExpect(status().isAccepted());
        loginWithCode(number, sms.codeNumber(2, number), null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("DISPLAY_NAME_REQUIRED"));
    }

    @Test
    void sendCodeWhenSixthInAnHourShouldReturn429() throws Exception {
        MobileNumber number = new MobileNumber("+919800000005");
        for (int i = 0; i < 5; i++) {
            sendLoginCode(number).andExpect(status().isAccepted());
        }

        sendLoginCode(number)
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists(HttpHeaders.RETRY_AFTER))
                .andExpect(jsonPath("$.code").value("TOO_MANY_ATTEMPTS"));
    }

    @Test
    void sendCodeWhenNoCountryCodeShouldReturn400() throws Exception {
        mockMvc.perform(post("/api/v1/auth/otp").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"mobileNumber": "9800000006"}"""))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"));
    }

    private String registerAndGetAccessToken(String email) throws Exception {
        return JsonPath.read(register(email, PASSWORD, "Binay").andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.accessToken");
    }

    private ResultActions addNumber(String accessToken, MobileNumber number) throws Exception {
        int before = sms.sentTo(number).size();
        mockMvc.perform(post("/api/v1/accounts/me/mobile-number/code")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"mobileNumber": "%s"}""".formatted(number.value())))
                .andExpect(status().isAccepted());
        return mockMvc.perform(put("/api/v1/accounts/me/mobile-number")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"mobileNumber": "%s", "code": "%s"}"""
                        .formatted(number.value(), sms.codeNumber(before + 1, number))));
    }

    private ResultActions sendLoginCode(MobileNumber number) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/otp")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"mobileNumber": "%s"}""".formatted(number.value())));
    }

    private ResultActions loginWithCode(MobileNumber number, String code, String displayName) throws Exception {
        String name = displayName == null ? "" : ", \"displayName\": \"" + displayName + "\"";
        return mockMvc.perform(post("/api/v1/auth/otp/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"mobileNumber": "%s", "code": "%s"%s}""".formatted(number.value(), code, name)));
    }
}
