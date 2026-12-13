package com.binaydungdung.quickcommerce.identity.login.controllers;

import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.identity.api.login.AuthenticationFailure;
import com.binaydungdung.quickcommerce.identity.api.login.AuthenticationService;
import com.binaydungdung.quickcommerce.identity.api.login.ClientInfo;
import com.binaydungdung.quickcommerce.identity.api.login.LoginCommand;
import com.binaydungdung.quickcommerce.identity.api.login.RefreshCommand;
import com.binaydungdung.quickcommerce.identity.api.login.SessionId;
import com.binaydungdung.quickcommerce.identity.api.login.TokenPair;
import com.binaydungdung.quickcommerce.identity.api.registration.ConfirmRegistrationCommand;
import com.binaydungdung.quickcommerce.identity.api.registration.RegistrationService;
import com.binaydungdung.quickcommerce.identity.api.registration.StartRegistrationCommand;
import com.binaydungdung.quickcommerce.identity.ratelimit.services.AuthRateLimits;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import com.binaydungdung.quickcommerce.shared.ratelimit.RateLimiter.Decision;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.stream.Stream;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Request mapping, validation and failure-to-status mapping. Security rules are tested in the server. */
@WebMvcTest(AuthController.class)
@AutoConfigureMockMvc(addFilters = false)
class AuthControllerTest {

    private static final TokenPair TOKENS = new TokenPair("access-token", Instant.parse("2026-11-24T10:15:00Z"),
            "refresh-token", Instant.parse("2026-12-24T10:00:00Z"));
    private static final String REGISTER_BODY = """
            {"email": "binay@example.com", "password": "long-enough", "displayName": "Binay"}""";
    private static final String CONFIRM_BODY = """
            {"token": "link-token"}""";

    @Autowired
    private MockMvc mockMvc;
    @MockitoBean
    private AuthenticationService authenticationService;
    @MockitoBean
    private RegistrationService registrationService;
    @MockitoBean
    private AuthRateLimits rateLimits;

    @BeforeEach
    void allowEveryRequest() {
        when(rateLimits.register(any(), any())).thenReturn(Decision.ALLOWED);
        when(rateLimits.confirmRegistration(any())).thenReturn(Decision.ALLOWED);
        when(rateLimits.login(any(), any())).thenReturn(Decision.ALLOWED);
        when(rateLimits.refresh(any())).thenReturn(Decision.ALLOWED);
    }

    @Test
    void registerShouldStartRegistrationAndReturn202WithoutBody() throws Exception {
        when(registrationService.startRegistration(any())).thenReturn(Result.success(null));

        mockMvc.perform(json(post("/api/v1/auth/register"), REGISTER_BODY))
                .andExpect(status().isAccepted())
                .andExpect(content().string(""));

        verify(registrationService).startRegistration(
                new StartRegistrationCommand("binay@example.com", "long-enough", "Binay"));
        verifyNoInteractions(authenticationService);
    }

    @Test
    void registerWhenPasswordIsWeakShouldReturn400() throws Exception {
        when(registrationService.startRegistration(any())).thenReturn(Result.failure(
                new AuthenticationFailure.WeakPassword("Password must be at least 8 characters")));

        mockMvc.perform(json(post("/api/v1/auth/register"), REGISTER_BODY))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("WEAK_PASSWORD"));
    }

    @Test
    void confirmRegistrationShouldPassTokenAndClientAndReturn201() throws Exception {
        when(registrationService.confirmRegistration(any())).thenReturn(Result.success(TOKENS));

        mockMvc.perform(json(post("/api/v1/auth/register/confirm"), CONFIRM_BODY)
                        .header(HttpHeaders.USER_AGENT, "QuickCommerce-iOS/2.3")
                        .with(remoteAddress("198.51.100.4")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.accessToken").value("access-token"))
                .andExpect(jsonPath("$.accessTokenExpiresAt").value("2026-11-24T10:15:00Z"))
                .andExpect(jsonPath("$.refreshToken").value("refresh-token"))
                .andExpect(jsonPath("$.refreshTokenExpiresAt").value("2026-12-24T10:00:00Z"));

        verify(registrationService).confirmRegistration(new ConfirmRegistrationCommand("link-token",
                new ClientInfo("QuickCommerce-iOS/2.3", "198.51.100.4")));
    }

    @Test
    void loginShouldReturn200WithTokenPair() throws Exception {
        when(authenticationService.login(any())).thenReturn(Result.success(TOKENS));

        mockMvc.perform(json(post("/api/v1/auth/login"), """
                        {"email": "binay@example.com", "password": "long-enough"}""")
                        .with(request -> {
                            request.setRemoteAddr("198.51.100.4");
                            return request;
                        }))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").value("access-token"));

        verify(authenticationService).login(new LoginCommand("binay@example.com", "long-enough",
                new ClientInfo(null, "198.51.100.4")));
    }

    @Test
    void refreshShouldReturn200WithNewPair() throws Exception {
        when(authenticationService.refresh(new RefreshCommand("old-refresh-token"))).thenReturn(Result.success(TOKENS));

        mockMvc.perform(json(post("/api/v1/auth/refresh"), """
                        {"refreshToken": "old-refresh-token"}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.refreshToken").value("refresh-token"));
    }

    @Test
    void authEndpointsWhenFieldsAreInvalidShouldReturn400BeforeService() throws Exception {
        mockMvc.perform(json(post("/api/v1/auth/register"), """
                        {"email": "not-an-email", "password": "long-enough", "displayName": ""}"""))
                .andExpect(status().isBadRequest());
        mockMvc.perform(json(post("/api/v1/auth/register/confirm"), """
                        {"token": ""}"""))
                .andExpect(status().isBadRequest());
        mockMvc.perform(json(post("/api/v1/auth/login"), """
                        {"email": "", "password": "long-enough"}"""))
                .andExpect(status().isBadRequest());
        mockMvc.perform(json(post("/api/v1/auth/refresh"), "{}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(authenticationService, registrationService);
    }

    @Test
    void authEndpointsShouldCheckRateLimitWithCallersIpAndEmail() throws Exception {
        when(registrationService.startRegistration(any())).thenReturn(Result.success(null));
        when(registrationService.confirmRegistration(any())).thenReturn(Result.success(TOKENS));
        when(authenticationService.login(any())).thenReturn(Result.success(TOKENS));
        when(authenticationService.refresh(any())).thenReturn(Result.success(TOKENS));

        mockMvc.perform(json(post("/api/v1/auth/register"), REGISTER_BODY)
                .with(remoteAddress("198.51.100.4")));
        mockMvc.perform(json(post("/api/v1/auth/register/confirm"), CONFIRM_BODY)
                .with(remoteAddress("198.51.100.4")));
        mockMvc.perform(json(post("/api/v1/auth/login"), """
                        {"email": "binay@example.com", "password": "long-enough"}""")
                .with(remoteAddress("198.51.100.4")));
        mockMvc.perform(json(post("/api/v1/auth/refresh"), """
                        {"refreshToken": "old-refresh-token"}""")
                .with(remoteAddress("198.51.100.4")));

        verify(rateLimits).register("198.51.100.4", "binay@example.com");
        verify(rateLimits).confirmRegistration("198.51.100.4");
        verify(rateLimits).login("198.51.100.4", "binay@example.com");
        verify(rateLimits).refresh("198.51.100.4");
    }

    @Test
    void loginWhenRateLimitedShouldReturn429WithRetryAfterBeforeService() throws Exception {
        when(rateLimits.login(anyString(), anyString())).thenReturn(Decision.denied(Duration.ofMillis(20_001)));

        mockMvc.perform(json(post("/api/v1/auth/login"), """
                        {"email": "binay@example.com", "password": "long-enough"}"""))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "21"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("TOO_MANY_ATTEMPTS"))
                .andExpect(content().string(not(containsString("binay@example.com"))));

        verifyNoInteractions(authenticationService);
    }

    @Test
    void registerWhenRateLimitedShouldNotStartRegistration() throws Exception {
        when(rateLimits.register(anyString(), anyString())).thenReturn(Decision.denied(Duration.ofMinutes(5)));

        mockMvc.perform(json(post("/api/v1/auth/register"), REGISTER_BODY))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "300"));

        verifyNoInteractions(registrationService);
    }

    @Test
    void refreshWhenRateLimitedShouldNeverSendZeroRetryAfter() throws Exception {
        when(rateLimits.refresh(anyString())).thenReturn(Decision.denied(Duration.ofMillis(1)));

        mockMvc.perform(json(post("/api/v1/auth/refresh"), """
                        {"refreshToken": "old-refresh-token"}"""))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().string(HttpHeaders.RETRY_AFTER, "1"));
    }

    static Stream<Arguments> failures() {
        return Stream.of(
                Arguments.of(new AuthenticationFailure.EmailAlreadyRegistered("binay@example.com"), 409,
                        "EMAIL_ALREADY_REGISTERED"),
                Arguments.of(new AuthenticationFailure.WeakPassword("Password must be at least 8 characters"), 400,
                        "WEAK_PASSWORD"),
                Arguments.of(new AuthenticationFailure.InvalidCredentials(), 401, "INVALID_CREDENTIALS"),
                Arguments.of(new AuthenticationFailure.AccountLocked(), 403, "ACCOUNT_LOCKED"),
                Arguments.of(new AuthenticationFailure.InvalidOrExpiredRefreshToken(), 401, "INVALID_REFRESH_TOKEN"),
                Arguments.of(new AuthenticationFailure.RefreshTokenReuseDetected(new AccountId(UUID.randomUUID())),
                        401, "INVALID_REFRESH_TOKEN"),
                Arguments.of(new AuthenticationFailure.InvalidOrExpiredRegistrationLink(), 400,
                        "INVALID_REGISTRATION_LINK"));
    }

    @ParameterizedTest
    @MethodSource("failures")
    void loginWhenServiceFailsShouldReturnEachFailuresStatusAndCode(AuthenticationFailure failure, int status, String code) throws Exception {
        when(authenticationService.login(any())).thenReturn(Result.failure(failure));

        mockMvc.perform(json(post("/api/v1/auth/login"), """
                        {"email": "binay@example.com", "password": "long-enough"}"""))
                .andExpect(status().is(status))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(status))
                .andExpect(jsonPath("$.code").value(code))
                .andExpect(jsonPath("$.detail").isNotEmpty());
    }

    @Test
    void confirmRegistrationWhenEmailTakenShouldNotRepeatEmail() throws Exception {
        when(registrationService.confirmRegistration(any())).thenReturn(
                Result.failure(new AuthenticationFailure.EmailAlreadyRegistered("binay@example.com")));

        mockMvc.perform(json(post("/api/v1/auth/register/confirm"), CONFIRM_BODY))
                .andExpect(status().isConflict())
                .andExpect(content().string(not(containsString("binay@example.com"))));
    }

    @Test
    void logoutShouldEndSessionNamedInAccessToken() throws Exception {
        UUID accountId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();

        mockMvc.perform(post("/api/v1/auth/logout").principal(caller(accountId, sessionId)))
                .andExpect(status().isNoContent());

        verify(authenticationService).logout(new AccountId(accountId), new SessionId(sessionId));
    }

    @Test
    void logoutAllShouldEndEverySessionOfAccount() throws Exception {
        UUID accountId = UUID.randomUUID();

        mockMvc.perform(post("/api/v1/auth/logout-all").principal(caller(accountId, UUID.randomUUID())))
                .andExpect(status().isNoContent());

        verify(authenticationService).revokeAllSessions(new AccountId(accountId));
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

    private static JwtAuthenticationToken caller(UUID accountId, UUID sessionId) {
        Jwt jwt = Jwt.withTokenValue("access-token")
                .header("alg", "RS256")
                .subject(accountId.toString())
                .claim("sid", sessionId.toString())
                .build();
        return new JwtAuthenticationToken(jwt);
    }
}