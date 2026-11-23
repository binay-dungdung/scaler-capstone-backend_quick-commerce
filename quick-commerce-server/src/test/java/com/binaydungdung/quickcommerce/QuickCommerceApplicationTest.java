package com.binaydungdung.quickcommerce;

import com.binaydungdung.quickcommerce.event.LoggingDomainEventPublisher;
import com.binaydungdung.quickcommerce.identity.api.AuthenticationFailure;
import com.binaydungdung.quickcommerce.identity.api.AuthenticationService;
import com.binaydungdung.quickcommerce.identity.api.ClientInfo;
import com.binaydungdung.quickcommerce.identity.api.RegisterAccountCommand;
import com.binaydungdung.quickcommerce.identity.api.TokenPair;
import com.binaydungdung.quickcommerce.shareddomain.event.DomainEventPublisher;
import com.binaydungdung.quickcommerce.shareddomain.outcome.Result;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.jpa.support.OpenEntityManagerInViewInterceptor;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;

import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "identity.password.bcrypt-strength=10")
@AutoConfigureMockMvc
class QuickCommerceApplicationTest {

    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    static {
        POSTGRES.start();
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("identity.jwt.private-key", QuickCommerceApplicationTest::newPrivateKeyPem);
    }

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
    void everythingElseNeedsAnAuthenticatedCaller() throws Exception {
        mockMvc.perform(get("/actuator/metrics")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/orders")).andExpect(status().isUnauthorized());
    }

    @Test
    void metricsIsExposedButEnvIsNot() throws Exception {
        mockMvc.perform(get("/actuator/metrics").with(user("binay")))
                .andExpect(status().isOk());
        mockMvc.perform(get("/actuator/env").with(user("binay")))
                .andExpect(status().isNotFound());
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
                Integer.class)).isEqualTo(2);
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

    private static String newPrivateKeyPem() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            String base64 = Base64.getMimeEncoder(64, new byte[]{'\n'})
                    .encodeToString(generator.generateKeyPair().getPrivate().getEncoded());
            return "-----BEGIN PRIVATE KEY-----\n" + base64 + "\n-----END PRIVATE KEY-----\n";
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}