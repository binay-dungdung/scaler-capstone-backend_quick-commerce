package com.binaydungdung.quickcommerce;

import com.binaydungdung.quickcommerce.event.LoggingDomainEventPublisher;
import com.binaydungdung.quickcommerce.identity.api.AccountId;
import com.binaydungdung.quickcommerce.identity.api.AuthenticationFailure;
import com.binaydungdung.quickcommerce.identity.api.AuthenticationService;
import com.binaydungdung.quickcommerce.identity.api.ClientInfo;
import com.binaydungdung.quickcommerce.identity.api.RegisterAccountCommand;
import com.binaydungdung.quickcommerce.identity.api.SessionId;
import com.binaydungdung.quickcommerce.identity.api.TokenPair;
import com.binaydungdung.quickcommerce.identity.session.ExpiredSessionCleanup;
import com.binaydungdung.quickcommerce.shareddomain.event.DomainEventPublisher;
import com.binaydungdung.quickcommerce.shareddomain.outcome.Result;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.jpa.support.OpenEntityManagerInViewInterceptor;
import org.springframework.scheduling.config.FixedDelayTask;
import org.springframework.scheduling.config.ScheduledTask;
import org.springframework.scheduling.config.ScheduledTaskHolder;
import org.springframework.scheduling.config.Task;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;

import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class QuickCommerceApplicationTest extends ServerTestBase {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ApplicationContext context;
    @Autowired
    private DomainEventPublisher domainEventPublisher;
    @Autowired
    private AuthenticationService authenticationService;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private JwtDecoder jwtDecoder;

    @Test
    void healthIsUpAndOpenToEveryone() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void livenessAndReadinessProbesAreUpAndOpen() throws Exception {
        mockMvc.perform(get("/actuator/health/liveness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
        mockMvc.perform(get("/actuator/health/readiness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void everythingElseNeedsAnAccessToken() throws Exception {
        mockMvc.perform(get("/actuator/metrics"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"));
        mockMvc.perform(get("/api/orders"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"));
    }

    @Test
    void aValidAccessTokenIsAccepted() throws Exception {
        String accessToken = registerAndGetAccessToken("binay+valid@example.com");

        mockMvc.perform(get("/actuator/metrics").header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
                .andExpect(status().isOk());
    }

    @Test
    void aTamperedAccessTokenIsRejected() throws Exception {
        String accessToken = registerAndGetAccessToken("binay+tampered@example.com");
        String tampered = accessToken.substring(0, accessToken.length() - 4) + "AAAA";

        mockMvc.perform(get("/actuator/metrics").header(HttpHeaders.AUTHORIZATION, "Bearer " + tampered))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE,
                        containsString("error=\"invalid_token\"")));
    }

    @Test
    void anAccessTokenStopsWorkingAsSoonAsItsSessionIsLoggedOut() throws Exception {
        String accessToken = registerAndGetAccessToken("binay+logout@example.com");
        Jwt jwt = jwtDecoder.decode(accessToken);

        authenticationService.logout(new AccountId(UUID.fromString(jwt.getSubject())),
                new SessionId(UUID.fromString(jwt.getClaimAsString("sid"))));

        mockMvc.perform(get("/actuator/metrics").header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE,
                        containsString("The session for this token has ended")));
    }

    @Test
    void metricsIsExposedButEnvIsNot() throws Exception {
        mockMvc.perform(get("/actuator/metrics").with(user("binay")))
                .andExpect(status().isOk());
        mockMvc.perform(get("/actuator/env").with(user("binay")))
                .andExpect(status().isNotFound());
    }

    @Test
    void apiDocsAreOffUnlessTurnedOn() throws Exception {
        mockMvc.perform(get("/v3/api-docs")).andExpect(status().isNotFound());
        mockMvc.perform(get("/swagger-ui.html")).andExpect(status().isNotFound());
        mockMvc.perform(get("/swagger-ui/index.html")).andExpect(status().isNotFound());
    }

    @Test
    void noDefaultUserOrGeneratedPasswordIsCreated() {
        assertThat(context.getBeanNamesForType(UserDetailsService.class)).isEmpty();
    }

    @Test
    void entitiesAreNotKeptOpenWhileTheResponseIsWritten() {
        assertThat(context.getBeanNamesForType(OpenEntityManagerInViewInterceptor.class)).isEmpty();
    }

    @Test
    void identityMigrationsRunAtStartup() {
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM identity.flyway_schema_history WHERE version IS NOT NULL AND success",
                Integer.class)).isEqualTo(3);
    }

    @Test
    void theSessionCleanupRunsEveryHourStartingAnHourAfterStartup() {
        String cleanupMethod = ExpiredSessionCleanup.class.getName() + ".runOnSchedule";
        List<Task> cleanupTasks = context.getBeansOfType(ScheduledTaskHolder.class).values().stream()
                .flatMap(holder -> holder.getScheduledTasks().stream())
                .map(ScheduledTask::getTask)
                .filter(task -> task.getRunnable().toString().equals(cleanupMethod))
                .toList();

        assertThat(cleanupTasks).singleElement().isInstanceOfSatisfying(FixedDelayTask.class, task -> {
            assertThat(task.getIntervalDuration()).isEqualTo(Duration.ofHours(1));
            assertThat(task.getInitialDelayDuration()).isEqualTo(Duration.ofHours(1));
        });
    }

    @Test
    void identityIsWiredIntoTheApp() {
        Result<TokenPair, AuthenticationFailure> result = authenticationService.register(
                new RegisterAccountCommand("binay@example.com", "long-enough", "Binay", ClientInfo.unknown()));

        assertThat(result.isSuccess()).isTrue();
        String accessToken = result.fold(TokenPair::accessToken, failure -> "");
        assertThat(accessToken).isNotBlank();
    }

    @Test
    void eventsArePublishedThroughTheLoggingPublisher() {
        assertThat(domainEventPublisher).isInstanceOf(LoggingDomainEventPublisher.class);
    }

    private String registerAndGetAccessToken(String email) {
        Result<TokenPair, AuthenticationFailure> result = authenticationService.register(
                new RegisterAccountCommand(email, "long-enough", "Binay", ClientInfo.unknown()));
        assertThat(result.isSuccess()).isTrue();
        return result.fold(TokenPair::accessToken, failure -> "");
    }

}