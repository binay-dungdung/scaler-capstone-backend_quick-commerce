package com.binaydungdung.quickcommerce.identity.otp.controllers;

import com.binaydungdung.quickcommerce.identity.api.login.AuthenticationFailure;
import com.binaydungdung.quickcommerce.identity.api.login.ClientInfo;
import com.binaydungdung.quickcommerce.identity.api.login.TokenPair;
import com.binaydungdung.quickcommerce.identity.api.otp.CodeSent;
import com.binaydungdung.quickcommerce.identity.api.otp.OtpLogin;
import com.binaydungdung.quickcommerce.identity.api.otp.OtpLoginCommand;
import com.binaydungdung.quickcommerce.identity.api.otp.OtpLoginService;
import com.binaydungdung.quickcommerce.identity.ratelimit.services.AuthRateLimits;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import com.binaydungdung.quickcommerce.shared.domain.phone.MobileNumber;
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
import java.time.Instant;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Request mapping, validation and failure-to-status mapping. Security rules are tested in the server. */
@WebMvcTest(OtpLoginController.class)
@AutoConfigureMockMvc(addFilters = false)
class OtpLoginControllerTest {

    private static final MobileNumber NUMBER = new MobileNumber("+919876543210");
    private static final String SEND_BODY = """
            {"mobileNumber": "+919876543210"}""";
    private static final String LOGIN_BODY = """
            {"mobileNumber": "+919876543210", "code": "041977"}""";

    @Autowired
    private MockMvc mockMvc;
    @MockitoBean
    private OtpLoginService otpLoginService;
    @MockitoBean
    private AuthRateLimits rateLimits;

    @BeforeEach
    void allowEveryRequest() {
        when(rateLimits.sendCode(any(), any())).thenReturn(Decision.ALLOWED);
        when(rateLimits.checkCode(any(), any())).thenReturn(Decision.ALLOWED);
    }

    @Test
    void sendCodeShouldReturn202WithHowLongCodeLasts() throws Exception {
        when(otpLoginService.sendLoginCode(NUMBER))
                .thenReturn(Result.success(new CodeSent(Duration.ofMinutes(5), Duration.ofSeconds(30))));

        mockMvc.perform(json(post("/api/v1/auth/otp"), SEND_BODY).with(remoteAddress("198.51.100.4")))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.expiresInSeconds").value(300))
                .andExpect(jsonPath("$.askAgainAfterSeconds").value(30));

        verify(rateLimits).sendCode("198.51.100.4", NUMBER);
    }

    @Test
    void loginWhenCodeIsRightShouldReturnTokens() throws Exception {
        Instant expiresAt = Instant.parse("2026-12-11T10:15:00Z");
        when(otpLoginService.loginWithCode(any())).thenReturn(Result.success(new OtpLogin(
                new TokenPair("access-token", expiresAt, "refresh-token", expiresAt.plus(Duration.ofDays(30))), false)));

        mockMvc.perform(json(post("/api/v1/auth/otp/login"), LOGIN_BODY)
                        .with(remoteAddress("198.51.100.4"))
                        .header(HttpHeaders.USER_AGENT, "QuickCommerce-Android/3.2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").value("access-token"))
                .andExpect(jsonPath("$.refreshToken").value("refresh-token"));

        verify(otpLoginService).loginWithCode(new OtpLoginCommand(NUMBER, "041977", null,
                new ClientInfo("QuickCommerce-Android/3.2", "198.51.100.4")));
        verify(rateLimits).checkCode("198.51.100.4", NUMBER);
    }

    @Test
    void loginWhenSigningUpShouldReturn201AndPassDisplayName() throws Exception {
        Instant expiresAt = Instant.parse("2026-12-11T10:15:00Z");
        when(otpLoginService.loginWithCode(any())).thenReturn(Result.success(new OtpLogin(
                new TokenPair("access-token", expiresAt, "refresh-token", expiresAt.plus(Duration.ofDays(30))), true)));

        mockMvc.perform(json(post("/api/v1/auth/otp/login"), """
                        {"mobileNumber": "+919876543210", "code": "041977", "displayName": "Binay"}""")
                        .with(remoteAddress("198.51.100.4")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.accessToken").value("access-token"));

        verify(otpLoginService).loginWithCode(new OtpLoginCommand(NUMBER, "041977", "Binay",
                new ClientInfo(null, "198.51.100.4")));
    }

    @Test
    void loginWhenNewNumberHasNoNameShouldAskForOne() throws Exception {
        when(otpLoginService.loginWithCode(any()))
                .thenReturn(Result.failure(new AuthenticationFailure.DisplayNameRequired()));

        mockMvc.perform(json(post("/api/v1/auth/otp/login"), LOGIN_BODY))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("DISPLAY_NAME_REQUIRED"));
        mockMvc.perform(json(post("/api/v1/auth/otp/login"), """
                        {"mobileNumber": "+919876543210", "code": "041977", "displayName": "%s"}"""
                        .formatted("b".repeat(101))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void sendCodeWhenCountryNotAllowedShouldReturn400() throws Exception {
        when(otpLoginService.sendLoginCode(NUMBER))
                .thenReturn(Result.failure(new AuthenticationFailure.CountryNotSupported(List.of("+91"))));

        mockMvc.perform(json(post("/api/v1/auth/otp"), SEND_BODY))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("COUNTRY_NOT_SUPPORTED"))
                .andExpect(jsonPath("$.detail").value("Codes can only be sent to numbers starting with +91"));
    }

    @Test
    void loginWhenCodeIsWrongShouldReturn400AndWhenLockedShouldReturn403() throws Exception {
        when(otpLoginService.loginWithCode(any()))
                .thenReturn(Result.failure(new AuthenticationFailure.InvalidOrExpiredCode()))
                .thenReturn(Result.failure(new AuthenticationFailure.AccountLocked()));

        mockMvc.perform(json(post("/api/v1/auth/otp/login"), LOGIN_BODY))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("INVALID_CODE"));
        mockMvc.perform(json(post("/api/v1/auth/otp/login"), LOGIN_BODY))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCOUNT_LOCKED"));
    }

    @Test
    void otpEndpointsWhenNumberOrCodeMalformedShouldReturn400() throws Exception {
        mockMvc.perform(json(post("/api/v1/auth/otp"), """
                        {"mobileNumber": "9876543210"}"""))
                .andExpect(status().isBadRequest());
        mockMvc.perform(json(post("/api/v1/auth/otp/login"), """
                        {"mobileNumber": "+919876543210", "code": "41977"}"""))
                .andExpect(status().isBadRequest());
        mockMvc.perform(json(post("/api/v1/auth/otp/login"), """
                        {"mobileNumber": "+919876543210"}"""))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(otpLoginService, rateLimits);
    }

    @Test
    void otpEndpointsWhenRateLimitedShouldReturn429BeforeService() throws Exception {
        when(rateLimits.sendCode(any(), any())).thenReturn(Decision.denied(Duration.ofMinutes(20)));
        when(rateLimits.checkCode(any(), any())).thenReturn(Decision.denied(Duration.ofSeconds(90)));

        mockMvc.perform(json(post("/api/v1/auth/otp"), SEND_BODY))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "1200"))
                .andExpect(jsonPath("$.code").value("TOO_MANY_ATTEMPTS"));
        mockMvc.perform(json(post("/api/v1/auth/otp/login"), LOGIN_BODY))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "90"));

        verifyNoInteractions(otpLoginService);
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
