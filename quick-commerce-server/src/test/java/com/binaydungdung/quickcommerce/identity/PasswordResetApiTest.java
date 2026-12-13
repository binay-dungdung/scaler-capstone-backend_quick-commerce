package com.binaydungdung.quickcommerce.identity;

import com.binaydungdung.quickcommerce.notification.api.EmailMessage;
import com.binaydungdung.quickcommerce.notification.testing.RecordingEmailSender;
import com.binaydungdung.quickcommerce.support.ServerTestBase;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Every request here comes from 127.0.0.1 and counts against the real per-IP password reset limits. */
class PasswordResetApiTest extends ServerTestBase {

    private static final String PASSWORD = "long-enough";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private RecordingEmailSender emails;

    @Test
    void resetPasswordShouldEndEverySessionAndAllowOnlyNewPassword() throws Exception {
        String email = "binay+api-reset@example.com";
        MvcResult registered = register(email, PASSWORD, "Binay").andExpect(status().isCreated()).andReturn();
        String accessToken = JsonPath.read(registered.getResponse().getContentAsString(), "$.accessToken");

        requestReset(email).andExpect(status().isAccepted()).andExpect(content().string(""));
        emailsSentTo(email);
        confirmReset(emails.lastTokenSentTo(email), "new-long-enough").andExpect(status().isNoContent());

        mockMvc.perform(get("/actuator/metrics").header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
                .andExpect(status().isUnauthorized());
        login(email, PASSWORD).andExpect(status().isUnauthorized());
        login(email, "new-long-enough").andExpect(status().isOk());
        assertThat(emailsSentTo(email)).extracting(EmailMessage::subject)
                .endsWith("Reset your Quick Commerce password", "Your Quick Commerce password was changed");
    }

    @Test
    void requestPasswordResetShouldAnswerSameWhetherOrNotEmailHasAccount() throws Exception {
        register("binay+api-reset-known@example.com", PASSWORD, "Binay").andExpect(status().isCreated());

        requestReset("Binay+Api-Reset-Known@Example.com").andExpect(status().isAccepted())
                .andExpect(content().string(""));
        requestReset("binay+api-reset-nobody@example.com").andExpect(status().isAccepted())
                .andExpect(content().string(""));

        List<EmailMessage> known = emailsSentTo("binay+api-reset-known@example.com");
        assertThat(known.get(known.size() - 1).body()).contains("#token=");
        assertThat(emailsSentTo("binay+api-reset-nobody@example.com")).singleElement()
                .extracting(EmailMessage::body).asString().contains("There is no account with this email");
    }

    @Test
    void resetPasswordWhenTokenIsMadeUpShouldReturnInvalidLink() throws Exception {
        confirmReset("made-up-token", "new-long-enough")
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("INVALID_PASSWORD_RESET_LINK"));
    }

    private ResultActions requestReset(String email) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/password-reset")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"email": "%s"}""".formatted(email)));
    }

    private ResultActions confirmReset(String token, String password) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/password-reset/confirm")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"token": "%s", "password": "%s"}""".formatted(token, password)));
    }

    private ResultActions login(String email, String password) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"email": "%s", "password": "%s"}""".formatted(email, password)));
    }
}