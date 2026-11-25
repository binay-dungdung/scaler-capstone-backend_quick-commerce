package com.binaydungdung.quickcommerce.identity.web;

import com.binaydungdung.quickcommerce.identity.api.AccountId;
import com.binaydungdung.quickcommerce.identity.api.AuthenticationFailure;
import com.binaydungdung.quickcommerce.identity.api.AuthenticationService;
import com.binaydungdung.quickcommerce.identity.api.ClientInfo;
import com.binaydungdung.quickcommerce.identity.api.LoginCommand;
import com.binaydungdung.quickcommerce.identity.api.RefreshCommand;
import com.binaydungdung.quickcommerce.identity.api.RegisterAccountCommand;
import com.binaydungdung.quickcommerce.identity.api.SessionId;
import com.binaydungdung.quickcommerce.identity.api.TokenPair;
import com.binaydungdung.quickcommerce.identity.ratelimit.AuthRateLimits;
import com.binaydungdung.quickcommerce.identity.ratelimit.RateLimiter.Decision;
import com.binaydungdung.quickcommerce.shareddomain.outcome.Result;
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

    @Autowired
    private MockMvc mockMvc;
    @MockitoBean
    private AuthenticationService authenticationService;
    @MockitoBean
    private AuthRateLimits rateLimits;

    @BeforeEach
    void allowEveryRequest() {
        when(rateLimits.register(any(), any())).thenReturn(Decision.ALLOWED);
        when(rateLimits.login(any(), any())).thenReturn(Decision.ALLOWED);
        when(rateLimits.refresh(any())).thenReturn(Decision.ALLOWED);
    }

    @Test
    void registerPassesTheFieldsAndTheClientToTheServiceAndReturns201() throws Exception {
        when(authenticationService.register(any())).thenReturn(Result.success(TOKENS));

        mockMvc.perform(json(post("/api/v1/auth/register"), """
                        {"email": "binay@example.com", "password": "long-enough", "displayName": "Binay"}""")
                        .header(HttpHeaders.USER_AGENT, "QuickCommerce-iOS/2.3")
                        .with(request -> {
                            request.setRemoteAddr("198.51.100.4");
                            return request;
                        }))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.accessToken").value("access-token"))
                .andExpect(jsonPath("$.accessTokenExpiresAt").value("2026-11-24T10:15:00Z"))
                .andExpect(jsonPath("$.refreshToken").value("refresh-token"))
                .andExpect(jsonPath("$.refreshTokenExpiresAt").value("2026-12-24T10:00:00Z"));

        verify(authenticationService).register(new RegisterAccountCommand("binay@example.com", "long-enough",
                "Binay", new ClientInfo("QuickCommerce-iOS/2.3", "198.51.100.4")));
    }

    @Test
    void loginReturns200WithTheTokenPair() throws Exception {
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
    void refreshReturns200WithTheNewPair() throws Exception {
        when(authenticationService.refresh(new RefreshCommand("old-refresh-token"))).thenReturn(Result.success(TOKENS));

        mockMvc.perform(json(post("/api/v1/auth/refresh"), """
                        {"refreshToken": "old-refresh-token"}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.refreshToken").value("refresh-token"));
    }

    @Test
    void invalidFieldsAreRejectedBeforeTheServiceIsCalled() throws Exception {
        mockMvc.perform(json(post("/api/v1/auth/register"), """
                        {"email": "not-an-email", "displayName": ""}"""))
                .andExpect(status().isBadRequest());
        mockMvc.perform(json(post("/api/v1/auth/login"), """
                        {"email": "", "password": "long-enough"}"""))
                .andExpect(status().isBadRequest());
        mockMvc.perform(json(post("/api/v1/auth/refresh"), "{}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(authenticationService);
    }

    @Test
    void eachOpenEndpointChecksItsLimitWithTheCallersIpAndEmail() throws Exception {
        when(authenticationService.register(any())).thenReturn(Result.success(TOKENS));
        when(authenticationService.login(any())).thenReturn(Result.success(TOKENS));
        when(authenticationService.refresh(any())).thenReturn(Result.success(TOKENS));

        mockMvc.perform(json(post("/api/v1/auth/register"), """
                        {"email": "binay@example.com", "password": "long-enough", "displayName": "Binay"}""")
                .with(remoteAddress("198.51.100.4")));
        mockMvc.perform(json(post("/api/v1/auth/login"), """
                        {"email": "binay@example.com", "password": "long-enough"}""")
                .with(remoteAddress("198.51.100.4")));
        mockMvc.perform(json(post("/api/v1/auth/refresh"), """
                        {"refreshToken": "old-refresh-token"}""")
                .with(remoteAddress("198.51.100.4")));

        verify(rateLimits).register("198.51.100.4", "binay@example.com");
        verify(rateLimits).login("198.51.100.4", "binay@example.com");
        verify(rateLimits).refresh("198.51.100.4");
    }

    @Test
    void aRateLimitedRequestGets429WithRetryAfterAndNeverReachesTheService() throws Exception {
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
    void retryAfterIsNeverZeroSeconds() throws Exception {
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
                        401, "INVALID_REFRESH_TOKEN"));
    }

    @ParameterizedTest
    @MethodSource("failures")
    void eachFailureHasItsOwnStatusAndCode(AuthenticationFailure failure, int status, String code) throws Exception {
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
    void theConflictDoesNotRepeatTheEmail() throws Exception {
        when(authenticationService.register(any())).thenReturn(
                Result.failure(new AuthenticationFailure.EmailAlreadyRegistered("binay@example.com")));

        mockMvc.perform(json(post("/api/v1/auth/register"), """
                        {"email": "binay@example.com", "password": "long-enough", "displayName": "Binay"}"""))
                .andExpect(status().isConflict())
                .andExpect(content().string(not(containsString("binay@example.com"))));
    }

    @Test
    void logoutEndsTheSessionNamedInTheAccessToken() throws Exception {
        UUID accountId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();

        mockMvc.perform(post("/api/v1/auth/logout").principal(caller(accountId, sessionId)))
                .andExpect(status().isNoContent());

        verify(authenticationService).logout(new AccountId(accountId), new SessionId(sessionId));
    }

    @Test
    void logoutAllEndsEverySessionOfTheAccountInTheAccessToken() throws Exception {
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