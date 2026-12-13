package com.binaydungdung.quickcommerce.identity.mobilenumber.controllers;

import com.binaydungdung.quickcommerce.identity.api.account.AccountDetails;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.identity.api.account.Role;
import com.binaydungdung.quickcommerce.identity.api.login.AuthenticationFailure;
import com.binaydungdung.quickcommerce.identity.api.mobilenumber.MobileNumberService;
import com.binaydungdung.quickcommerce.identity.api.mobilenumber.VerifyMobileNumberCommand;
import com.binaydungdung.quickcommerce.identity.api.otp.CodeSent;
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

import java.security.Principal;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Request mapping and the JSON shape; the caller is the principal the access token would set. */
@WebMvcTest(MobileNumberController.class)
@AutoConfigureMockMvc(addFilters = false)
class MobileNumberControllerTest {

    private static final AccountId BINAY = new AccountId(UUID.fromString("0f3c9a52-7d1e-4b6a-8c2f-5e9d1a7b3c40"));
    private static final Principal CALLER = BINAY.value()::toString;
    private static final MobileNumber NUMBER = new MobileNumber("+919876543210");
    private static final String VERIFY_BODY = """
            {"mobileNumber": "+919876543210", "code": "041977"}""";

    @Autowired
    private MockMvc mockMvc;
    @MockitoBean
    private MobileNumberService mobileNumberService;
    @MockitoBean
    private AuthRateLimits rateLimits;

    @BeforeEach
    void allowEveryRequest() {
        when(rateLimits.sendCode(any(), any())).thenReturn(Decision.ALLOWED);
        when(rateLimits.checkCode(any(), any())).thenReturn(Decision.ALLOWED);
    }

    @Test
    void sendCodeShouldSendForCallersAccount() throws Exception {
        when(mobileNumberService.sendVerificationCode(BINAY, NUMBER))
                .thenReturn(Result.success(new CodeSent(Duration.ofMinutes(5), Duration.ofSeconds(30))));

        mockMvc.perform(json(post("/api/v1/accounts/me/mobile-number/code"), """
                        {"mobileNumber": "+919876543210"}""").principal(CALLER))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.expiresInSeconds").value(300))
                .andExpect(jsonPath("$.askAgainAfterSeconds").value(30));
    }

    @Test
    void verifyMobileNumberWhenCodeIsRightShouldReturnAccountWithNumber() throws Exception {
        when(mobileNumberService.verifyMobileNumber(new VerifyMobileNumberCommand(BINAY, NUMBER, "041977")))
                .thenReturn(Result.success(new AccountDetails(BINAY, "binay@example.com", "Binay", NUMBER.value(),
                        Set.of(Role.CUSTOMER), false, false, Instant.parse("2026-12-01T10:00:00Z"))));

        mockMvc.perform(json(put("/api/v1/accounts/me/mobile-number"), VERIFY_BODY).principal(CALLER))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.id").value(BINAY.value().toString()))
                .andExpect(jsonPath("$.mobileNumber").value("+919876543210"));
    }

    @Test
    void verifyMobileNumberWhenCodeIsWrongShouldReturn400Not401() throws Exception {
        when(mobileNumberService.verifyMobileNumber(any()))
                .thenReturn(Result.failure(new AuthenticationFailure.InvalidOrExpiredCode()));

        mockMvc.perform(json(put("/api/v1/accounts/me/mobile-number"), VERIFY_BODY).principal(CALLER))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_CODE"));
    }

    @Test
    void verifyMobileNumberWhenNumberHasOwnAccountShouldReturn409() throws Exception {
        when(mobileNumberService.verifyMobileNumber(any()))
                .thenReturn(Result.failure(new AuthenticationFailure.MobileNumberHasOwnAccount()));

        mockMvc.perform(json(put("/api/v1/accounts/me/mobile-number"), VERIFY_BODY).principal(CALLER))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("MOBILE_NUMBER_HAS_ITS_OWN_ACCOUNT"));
    }

    @Test
    void removeMobileNumberShouldReturn204() throws Exception {
        when(mobileNumberService.removeMobileNumber(BINAY)).thenReturn(Result.success(true));

        mockMvc.perform(delete("/api/v1/accounts/me/mobile-number").principal(CALLER))
                .andExpect(status().isNoContent());

        verify(mobileNumberService).removeMobileNumber(BINAY);
    }

    @Test
    void removeMobileNumberWhenAccountHasNoEmailShouldReturn409() throws Exception {
        when(mobileNumberService.removeMobileNumber(BINAY))
                .thenReturn(Result.failure(new AuthenticationFailure.MobileNumberNeededToLogIn()));

        mockMvc.perform(delete("/api/v1/accounts/me/mobile-number").principal(CALLER))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("MOBILE_NUMBER_NEEDED_TO_LOG_IN"));
    }

    @Test
    void verifyMobileNumberWhenRateLimitedShouldReturn429BeforeService() throws Exception {
        when(rateLimits.checkCode(any(), any())).thenReturn(Decision.denied(Duration.ofSeconds(90)));

        mockMvc.perform(json(put("/api/v1/accounts/me/mobile-number"), VERIFY_BODY).principal(CALLER))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "90"));

        verifyNoInteractions(mobileNumberService);
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request, String body) {
        return request.contentType(MediaType.APPLICATION_JSON).content(body);
    }
}
