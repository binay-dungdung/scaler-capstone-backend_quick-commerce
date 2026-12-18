package com.binaydungdung.quickcommerce.support;

import com.binaydungdung.quickcommerce.QuickCommerceApplication;
import com.binaydungdung.quickcommerce.messaging.testing.Eventually;
import com.binaydungdung.quickcommerce.messaging.testing.TestKafka;
import com.binaydungdung.quickcommerce.notification.api.EmailMessage;
import com.binaydungdung.quickcommerce.notification.email.services.EmailOutboxSender;
import com.binaydungdung.quickcommerce.notification.testing.RecordingEmailSender;
import com.binaydungdung.quickcommerce.notification.testing.RecordingSmsSender;
import com.binaydungdung.quickcommerce.search.testing.TestElasticsearch;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Starts one Postgres container, one Redis container, one Kafka container, one Elasticsearch container and one app
 * context, shared by every server test class. The search index is on, so searches go through Elasticsearch. The event
 * relay runs every 100 ms and consumers retry quickly, so a test waits for what consumers do with {@link
 * com.binaydungdung.quickcommerce.messaging.testing.Eventually}. Every MockMvc request comes from 127.0.0.1, so the
 * per-IP limits for register, confirming a registration and login are raised here; per-email limits and the refresh
 * limit keep their real values. Emails are kept by {@link RecordingEmailSender} instead of being sent, so a test
 * registers the way a person does: it registers, reads the token from the emailed link and confirms the registration
 * with it. SMS are kept by {@link RecordingSmsSender} in the same way, so a test reads the OTP code from it. The
 * outbox and the refund job run only when a test calls them, so a scheduled run never races a test; their schedules
 * are pushed to an hour here. The app runs mid-rotation: {@link #SIGNING_KEY_ID} signs, and {@link #NEXT_KEY_ID} is
 * published but starts signing only in 2100. New payments go to the simulated gateway, whose webhooks are signed with
 * {@link #WEBHOOK_SECRET}. Razorpay and Stripe are turned on too, so that their webhooks are there, with {@link
 * #RAZORPAY_WEBHOOK_SECRET} and {@link #STRIPE_WEBHOOK_SECRET}; their API addresses go nowhere, since no test opens a
 * payment there. Metrics export and tracing are on, as in the app, which Spring Boot tests leave off unless asked.
 * Actuator stays on the API port here, because MockMvc has no second port to reach; ManagementPortApiTest checks the
 * real setup. A caller made with {@code user(...)} for a store endpoint is named by an account id, as the access
 * token's subject would name it, because store endpoints read the account from the name. Browser apps on {@link
 * #WEB_APP_ORIGIN} may call the API, as the live delivery demo does when it runs with npm run dev.
 */
@SpringBootTest(classes = QuickCommerceApplication.class)
@AutoConfigureMockMvc
@AutoConfigureObservability
@TestPropertySource(properties = {
        "identity.password.bcrypt-strength=10",
        "management.server.port=",
        "identity.rate-limit.register-per-ip.requests=1000",
        "identity.rate-limit.confirm-registration-per-ip.requests=1000",
        "identity.rate-limit.login-per-ip.requests=1000",
        "notification.email.outbox.interval=PT1H",
        "messaging.outbox.interval=PT0.1S",
        "messaging.retry.attempts=2",
        "messaging.retry.first-delay=PT0.2S",
        "messaging.retry.max-delay=PT1S",
        "search.index.check-interval=PT1S",
        "payment.refunds.interval=PT1H",
        "payment.new-payments-gateway=SIMULATED",
        "payment.simulated.enabled=true",
        "payment.simulated.webhook-secret=" + ServerTestBase.WEBHOOK_SECRET,
        "payment.razorpay.enabled=true",
        "payment.razorpay.base-url=http://127.0.0.1:9",
        "payment.razorpay.key-id=rzp_test_servertests",
        "payment.razorpay.key-secret=server-test-key-secret",
        "payment.razorpay.webhook-secret=" + ServerTestBase.RAZORPAY_WEBHOOK_SECRET,
        "payment.stripe.enabled=true",
        "payment.stripe.base-url=http://127.0.0.1:9",
        "payment.stripe.secret-key=sk_test_servertests",
        "payment.stripe.publishable-key=pk_test_servertests",
        "payment.stripe.webhook-secret=" + ServerTestBase.STRIPE_WEBHOOK_SECRET,
        "identity.otp.secret=" + ServerTestBase.OTP_SECRET,
        "cors.allowed-origins=" + ServerTestBase.WEB_APP_ORIGIN
})
@Import(ServerTestBase.TestEmail.class)
public abstract class ServerTestBase {

    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");
    private static final GenericContainer<?> REDIS =
            new GenericContainer<>(DockerImageName.parse("redis:7-alpine")).withExposedPorts(6379);
    protected static final String SIGNING_KEY_ID = "test-key-1";
    protected static final String NEXT_KEY_ID = "test-key-2";
    protected static final String WEBHOOK_SECRET = "server-test-webhook-secret-32-chars-long";
    protected static final String RAZORPAY_WEBHOOK_SECRET = "server-test-razorpay-secret-32-chars-long";
    protected static final String STRIPE_WEBHOOK_SECRET = "whsec_server-test-stripe-secret-32-chars";
    protected static final String OTP_SECRET = "server-test-otp-secret-at-least-32-chars";
    protected static final String WEB_APP_ORIGIN = "http://localhost:5173";
    protected static final RequestPostProcessor PLATFORM_ADMIN =
            user("4c2f8d61-0b6e-4a8e-9a57-2f0d3c8b1e01").roles("PLATFORM_ADMIN");

    static {
        POSTGRES.start();
        REDIS.start();
    }

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private RecordingEmailSender emails;
    @Autowired
    private EmailOutboxSender emailOutboxSender;
    @Autowired
    private JdbcTemplate jdbc;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.data.redis.host", REDIS::getHost);
        registry.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
        TestKafka.register(registry);
        TestElasticsearch.register(registry);
        registry.add("identity.jwt.signing-keys[0].key-id", () -> SIGNING_KEY_ID);
        registry.add("identity.jwt.signing-keys[0].private-key", ServerTestBase::newPrivateKeyPem);
        registry.add("identity.jwt.signing-keys[1].key-id", () -> NEXT_KEY_ID);
        registry.add("identity.jwt.signing-keys[1].private-key", ServerTestBase::newPrivateKeyPem);
        registry.add("identity.jwt.signing-keys[1].active-from", () -> "2100-01-01T00:00:00Z");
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

    /**
     * A new store operator who runs the store: an account with the STORE_OPERATOR role, written straight to the
     * database to skip registering, and put in the store by a platform admin through the API.
     */
    protected RequestPostProcessor operatorOf(String store) throws Exception {
        UUID accountId = staffAccount("STORE_OPERATOR");
        mockMvc.perform(put("/api/v1/admin/stores/{id}/operators/{accountId}", store, accountId).with(PLATFORM_ADMIN))
                .andExpect(status().isOk());
        return user(accountId.toString()).roles("STORE_OPERATOR");
    }

    /** A new active account with only the role, written straight to the database; returns its id. */
    protected UUID staffAccount(String role) {
        UUID accountId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO identity.accounts (id, email, password_hash, display_name, status, created_at)
                VALUES (?, ?, 'not-a-real-hash', 'Binay', 'ACTIVE', now())""",
                accountId, "binay+" + accountId + "@example.com");
        jdbc.update("INSERT INTO identity.account_roles (account_id, role) VALUES (?, ?)", accountId, role);
        return accountId;
    }

    /** Registers, confirms with the emailed link and returns the answer of the confirm request. */
    protected ResultActions register(String email, String password, String displayName) throws Exception {
        return confirmRegistration(registrationToken(email, password, displayName));
    }

    /** Registers and returns the token from the emailed link. */
    protected String registrationToken(String email, String password, String displayName) throws Exception {
        startRegistration(email, password, displayName).andExpect(status().isAccepted());
        emailOutboxSender.sendDue();
        return emails.lastTokenSentTo(email);
    }

    /** Sends what is in the outbox, then returns every email sent to the address. */
    protected List<EmailMessage> emailsSentTo(String email) {
        emailOutboxSender.sendDue();
        return emails.sentTo(email);
    }

    /**
     * Waits until at least count emails were sent to the address, sending what is in the outbox each time, and returns
     * them. For emails a Kafka consumer queues, which happens shortly after the change they are about.
     */
    protected List<EmailMessage> emailsSentTo(String email, int count) {
        long deadline = System.nanoTime() + Eventually.TIMEOUT.toNanos();
        List<EmailMessage> sent = emailsSentTo(email);
        while (sent.size() < count && System.nanoTime() < deadline) {
            sleep();
            sent = emailsSentTo(email);
        }
        return sent;
    }

    private static void sleep() {
        try {
            Thread.sleep(50);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AssertionError("Interrupted while waiting for emails", e);
        }
    }

    protected ResultActions startRegistration(String email, String password, String displayName) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"email": "%s", "password": "%s", "displayName": "%s"}"""
                        .formatted(email, password, displayName)));
    }

    protected ResultActions confirmRegistration(String token) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/register/confirm")
                .contentType(MediaType.APPLICATION_JSON)
                .content(confirmRegistrationJson(token)));
    }

    protected static String confirmRegistrationJson(String token) {
        return """
                {"token": "%s"}""".formatted(token);
    }

    @TestConfiguration
    static class TestEmail {

        @Bean
        @Primary
        RecordingEmailSender recordingEmailSender() {
            return new RecordingEmailSender();
        }

        @Bean
        @Primary
        RecordingSmsSender recordingSmsSender() {
            return new RecordingSmsSender();
        }
    }
}