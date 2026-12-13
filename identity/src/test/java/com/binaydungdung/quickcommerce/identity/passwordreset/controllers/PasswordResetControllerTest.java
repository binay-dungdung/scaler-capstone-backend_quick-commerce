package com.binaydungdung.quickcommerce.identity.passwordreset.controllers;

import com.binaydungdung.quickcommerce.identity.api.login.AuthenticationFailure;
import com.binaydungdung.quickcommerce.identity.api.passwordreset.PasswordResetService;
import com.binaydungdung.quickcommerce.identity.api.passwordreset.RequestPasswordResetCommand;
import com.binaydungdung.quickcommerce.identity.api.passwordreset.ResetPasswordCommand;
import com.binaydungdung.quickcommerce.identity.ratelimit.services.AuthRateLimits;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import com.binaydungdung.quickcommerce.shared.ratelimit.RateLimiter.Decision;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.Duration;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Request mapping, validation and failure-to-status mapping. Security rules are tested in the server. */
@WebMvcTest(PasswordResetController.class)
@AutoConfigureMockMvc(addFilters = false)
class PasswordResetControllerTest {

    private static final String REQUEST_BODY = """
            {"email": "binay@example.com"}""";
    private static final String CONFIRM_BODY = """
            {"token": "link-token", "password": "new-long-enough"}""";

    @Autowired
    private MockMvc mockMvc;
    @MockitoBean
    private PasswordResetService passwordResetService;
    @MockitoBean
    private AuthRateLimits rateLimits;

    @BeforeEach
    void allowEveryRequest() {
        when(rateLimits.passwordReset(any(), any())).thenReturn(Decision.ALLOWED);
        when(rateLimits.confirmPasswordReset(any())).thenReturn(Decision.ALLOWED);
    }

    @Test
    void requestPasswordResetShouldReturn202WithoutBody() throws Exception {
        mockMvc.perform(json(post("/api/v1/auth/password-reset"), REQUEST_BODY)
                        .with(remoteAddress("198.51.100.4")))
                .andExpect(status().isAccepted())
                .andExpect(content().string(""));

        verify(passwordResetService).requestPasswordReset(new RequestPasswordResetCommand("binay@example.com"));
        verify(rateLimits).passwordReset("198.51.100.4", "binay@example.com");
    }

    @Test
    void resetPasswordShouldReturn204() throws Exception {
        when(passwordResetService.resetPassword(any())).thenReturn(Result.success(null));

        mockMvc.perform(json(post("/api/v1/auth/password-reset/confirm"), CONFIRM_BODY)
                        .with(remoteAddress("198.51.100.4")))
                .andExpect(status().isNoContent());

        verify(passwordResetService).resetPassword(new ResetPasswordCommand("link-token", "new-long-enough"));
        verify(rateLimits).confirmPasswordReset("198.51.100.4");
    }

    @Test
    void resetPasswordWhenLinkIsInvalidShouldReturn400WithCode() throws Exception {
        when(passwordResetService.resetPassword(any()))
                .thenReturn(Result.failure(new AuthenticationFailure.InvalidOrExpiredPasswordResetLink()));

        mockMvc.perform(json(post("/api/v1/auth/password-reset/confirm"), CONFIRM_BODY))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("INVALID_PASSWORD_RESET_LINK"));
    }

    @Test
    void resetPasswordWhenPasswordWeakShouldReturn400AndWhenLockedShouldReturn403() throws Exception {
        when(passwordResetService.resetPassword(any()))
                .thenReturn(Result.failure(new AuthenticationFailure.WeakPassword("Password must be at least 8 characters")))
                .thenReturn(Result.failure(new AuthenticationFailure.AccountLocked()));

        mockMvc.perform(json(post("/api/v1/auth/password-reset/confirm"), CONFIRM_BODY))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("WEAK_PASSWORD"));
        mockMvc.perform(json(post("/api/v1/auth/password-reset/confirm"), CONFIRM_BODY))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCOUNT_LOCKED"));
    }

    @Test
    void passwordResetWhenFieldsAreInvalidShouldReturn400BeforeService() throws Exception {
        mockMvc.perform(json(post("/api/v1/auth/password-reset"), """
                        {"email": "not-an-email"}"""))
                .andExpect(status().isBadRequest());
        mockMvc.perform(json(post("/api/v1/auth/password-reset/confirm"), """
                        {"token": "", "password": "new-long-enough"}"""))
                .andExpect(status().isBadRequest());
        mockMvc.perform(json(post("/api/v1/auth/password-reset/confirm"), """
                        {"token": "link-token"}"""))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(passwordResetService);
    }

    @Test
    void passwordResetWhenRateLimitedShouldReturn429BeforeService() throws Exception {
        when(rateLimits.passwordReset(anyString(), anyString())).thenReturn(Decision.denied(Duration.ofMinutes(5)));
        when(rateLimits.confirmPasswordReset(anyString())).thenReturn(Decision.denied(Duration.ofSeconds(30)));

        mockMvc.perform(json(post("/api/v1/auth/password-reset"), REQUEST_BODY))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "300"))
                .andExpect(jsonPath("$.code").value("TOO_MANY_ATTEMPTS"))
                .andExpect(content().string(not(containsString("binay@example.com"))));
        mockMvc.perform(json(post("/api/v1/auth/password-reset/confirm"), CONFIRM_BODY))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "30"));

        verifyNoInteractions(passwordResetService);
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    private static RequestPostProcessor remoteAddress(String address) {
        return request -> {
            request.setRemoteAddr(address);
            return request;
        };
    }
}