package com.binaydungdung.quickcommerce;

import com.binaydungdung.quickcommerce.cart.services.CartCleanup;
import com.binaydungdung.quickcommerce.delivery.services.RiderAssigner;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.identity.api.login.AuthenticationFailure;
import com.binaydungdung.quickcommerce.identity.api.login.AuthenticationService;
import com.binaydungdung.quickcommerce.identity.api.login.ClientInfo;
import com.binaydungdung.quickcommerce.identity.api.login.LoginCommand;
import com.binaydungdung.quickcommerce.identity.api.login.SessionId;
import com.binaydungdung.quickcommerce.identity.api.login.TokenPair;
import com.binaydungdung.quickcommerce.identity.api.registration.RegisterAccountCommand;
import com.binaydungdung.quickcommerce.identity.login.services.ExpiredSessionCleanup;
import com.binaydungdung.quickcommerce.identity.passwordreset.services.PasswordResetCleanup;
import com.binaydungdung.quickcommerce.identity.registration.services.PendingRegistrationCleanup;
import com.binaydungdung.quickcommerce.inventory.services.EndedReservationCleanup;
import com.binaydungdung.quickcommerce.inventory.services.ReservationExpiry;
import com.binaydungdung.quickcommerce.messaging.services.OutboxBacklog;
import com.binaydungdung.quickcommerce.messaging.services.OutboxCleanup;
import com.binaydungdung.quickcommerce.messaging.services.OutboxEventPublisher;
import com.binaydungdung.quickcommerce.messaging.services.OutboxRelay;
import com.binaydungdung.quickcommerce.notification.email.services.EmailOutboxBacklog;
import com.binaydungdung.quickcommerce.notification.email.services.EmailOutboxCleanup;
import com.binaydungdung.quickcommerce.notification.email.services.EmailOutboxSender;
import com.binaydungdung.quickcommerce.notification.email.services.LoggingEmailSender;
import com.binaydungdung.quickcommerce.ordering.services.CheckoutCleanup;
import com.binaydungdung.quickcommerce.ordering.services.ConfirmedOrderBacklog;
import com.binaydungdung.quickcommerce.payment.services.GatewayEventCleanup;
import com.binaydungdung.quickcommerce.payment.services.RefundSender;
import com.binaydungdung.quickcommerce.shared.domain.events.DomainEventPublisher;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import com.binaydungdung.quickcommerce.support.ServerTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.actuate.mail.MailHealthIndicator;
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
import org.springframework.test.web.servlet.MockMvc;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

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
    void healthShouldBeUpAndPublic() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void livenessAndReadinessShouldBeUpAndPublic() throws Exception {
        mockMvc.perform(get("/actuator/health/liveness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
        mockMvc.perform(get("/actuator/health/readiness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void requestWhenNoAccessTokenShouldReturn401() throws Exception {
        mockMvc.perform(get("/actuator/metrics"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"));
        mockMvc.perform(get("/api/orders"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"));
    }

    @Test
    void requestWhenAccessTokenIsValidShouldBeAccepted() throws Exception {
        String accessToken = adminAccessToken("binay+valid@example.com");

        mockMvc.perform(get("/actuator/metrics").header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
                .andExpect(status().isOk());
    }

    @Test
    void actuatorWhenNotHealthOrInfoShouldNeedPlatformAdmin() throws Exception {
        String accessToken = registerAndGetAccessToken("binay+customer@example.com");

        mockMvc.perform(get("/actuator/metrics").header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/actuator/metrics/notification.email.outbox.waiting")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/actuator").header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/actuator/health").header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
                .andExpect(status().isOk());
    }

    @Test
    void requestWhenAccessTokenIsTamperedShouldReturn401() throws Exception {
        String accessToken = registerAndGetAccessToken("binay+tampered@example.com");
        String tampered = accessToken.substring(0, accessToken.length() - 4) + "AAAA";

        mockMvc.perform(get("/actuator/metrics").header(HttpHeaders.AUTHORIZATION, "Bearer " + tampered))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE,
                        containsString("error=\"invalid_token\"")));
    }

    @Test
    void requestWhenSessionLoggedOutShouldReturn401() throws Exception {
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
    void actuatorShouldExposeMetricsButNotEnv() throws Exception {
        mockMvc.perform(get("/actuator/metrics").with(user("binay").roles("PLATFORM_ADMIN")))
                .andExpect(status().isOk());
        mockMvc.perform(get("/actuator/env").with(user("binay").roles("PLATFORM_ADMIN")))
                .andExpect(status().isNotFound());
    }

    @Test
    void prometheusWhenActuatorSharesApiPortShouldNeedPlatformAdmin() throws Exception {
        mockMvc.perform(get("/actuator/prometheus"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/actuator/prometheus").with(user("binay").roles("CUSTOMER")))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/actuator/prometheus").with(user("binay").roles("PLATFORM_ADMIN")))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("application=\"quick-commerce-server\"")));
    }

    @Test
    void apiDocsWhenNotTurnedOnShouldReturn404() throws Exception {
        mockMvc.perform(get("/v3/api-docs")).andExpect(status().isNotFound());
        mockMvc.perform(get("/swagger-ui.html")).andExpect(status().isNotFound());
        mockMvc.perform(get("/swagger-ui/index.html")).andExpect(status().isNotFound());
    }

    @Test
    void contextShouldCreateNoDefaultUserOrPassword() {
        assertThat(context.getBeanNamesForType(UserDetailsService.class)).isEmpty();
    }

    @Test
    void openInViewShouldBeOff() {
        assertThat(context.getBeanNamesForType(OpenEntityManagerInViewInterceptor.class)).isEmpty();
    }

    @Test
    void flywayShouldMigrateEachSchemaWithOwnHistory() {
        assertThat(jdbc.queryForList(
                "SELECT script FROM messaging.flyway_schema_history WHERE version IS NOT NULL AND success "
                        + "ORDER BY installed_rank", String.class))
                .containsExactly("V1__create_outbox_and_dead_letters.sql", "V2__add_trace_parent_to_outbox_events.sql");
        assertThat(jdbc.queryForList(
                "SELECT script FROM notification.flyway_schema_history WHERE version IS NOT NULL AND success",
                String.class))
                .containsExactly("V1__create_email_outbox.sql");
        assertThat(jdbc.queryForList(
                "SELECT version FROM identity.flyway_schema_history WHERE version IS NOT NULL AND success "
                        + "ORDER BY installed_rank", String.class))
                .containsExactly("1", "2", "3", "4", "5", "6", "7", "8", "9", "10");
        assertThat(jdbc.queryForObject("SELECT to_regclass('identity.email_outbox')::text", String.class)).isNull();
        assertThat(jdbc.queryForList(
                "SELECT script FROM storenetwork.flyway_schema_history WHERE version IS NOT NULL AND success "
                        + "ORDER BY installed_rank", String.class))
                .containsExactly("V1__create_dark_stores.sql", "V2__create_store_operators.sql");
        assertThat(jdbc.queryForList(
                "SELECT script FROM catalog.flyway_schema_history WHERE version IS NOT NULL AND success "
                        + "ORDER BY installed_rank", String.class))
                .containsExactly("V1__create_categories_and_products.sql", "V2__count_product_versions.sql");
        assertThat(jdbc.queryForList(
                "SELECT script FROM inventory.flyway_schema_history WHERE version IS NOT NULL AND success "
                        + "ORDER BY installed_rank", String.class))
                .containsExactly("V1__create_stock_and_reservations.sql", "V2__hold_reservations_until_picked.sql",
                        "V3__record_who_moved_stock.sql", "V4__index_ended_reservations.sql",
                        "V5__count_stock_versions.sql");
        assertThat(jdbc.queryForList(
                "SELECT script FROM cart.flyway_schema_history WHERE version IS NOT NULL AND success",
                String.class))
                .containsExactly("V1__create_carts.sql");
        assertThat(jdbc.queryForList(
                "SELECT script FROM ordering.flyway_schema_history WHERE version IS NOT NULL AND success "
                        + "ORDER BY installed_rank", String.class))
                .containsExactly("V1__create_checkouts_and_orders.sql", "V2__add_online_payment.sql",
                        "V3__record_who_changed_order_status.sql", "V4__index_confirmed_orders.sql",
                        "V5__add_rider_status_changes.sql", "V6__add_delivery_promise.sql");
        assertThat(jdbc.queryForList(
                "SELECT script FROM payment.flyway_schema_history WHERE version IS NOT NULL AND success "
                        + "ORDER BY installed_rank", String.class))
                .containsExactly("V1__create_payments.sql", "V2__add_payment_gateway.sql",
                        "V3__add_stripe_gateway.sql", "V4__add_first_gateway_call.sql", "V5__create_refunds.sql",
                        "V6__add_checkout_and_order_closing.sql", "V7__index_gateway_events_received_at.sql");
        assertThat(jdbc.queryForList(
                "SELECT script FROM delivery.flyway_schema_history WHERE version IS NOT NULL AND success "
                        + "ORDER BY installed_rank", String.class))
                .containsExactly("V1__create_riders.sql", "V2__create_deliveries.sql",
                        "V3__add_delivery_customer.sql", "V4__add_delivery_version.sql");
        assertThat(jdbc.queryForList(
                "SELECT script FROM audit.flyway_schema_history WHERE version IS NOT NULL AND success",
                String.class))
                .containsExactly("V1__create_audit_records.sql");
    }

    @Test
    void sessionCleanupShouldRunHourlyStartingAnHourAfterStartup() {
        assertRunsEveryHourStartingAnHourAfterStartup(ExpiredSessionCleanup.class.getName() + ".runOnSchedule");
    }

    @Test
    void pendingRegistrationCleanupShouldRunHourlyStartingAnHourAfterStartup() {
        assertRunsEveryHourStartingAnHourAfterStartup(PendingRegistrationCleanup.class.getName() + ".runOnSchedule");
    }

    @Test
    void passwordResetCleanupShouldRunHourlyStartingAnHourAfterStartup() {
        assertRunsEveryHourStartingAnHourAfterStartup(PasswordResetCleanup.class.getName() + ".runOnSchedule");
    }

    @Test
    void emailOutboxCleanupShouldRunHourlyStartingAnHourAfterStartup() {
        assertRunsEveryHourStartingAnHourAfterStartup(EmailOutboxCleanup.class.getName() + ".runOnSchedule");
    }

    @Test
    void cartCleanupShouldRunHourlyStartingAnHourAfterStartup() {
        assertRunsEveryHourStartingAnHourAfterStartup(CartCleanup.class.getName() + ".runOnSchedule");
    }

    @Test
    void checkoutCleanupShouldRunHourlyStartingAnHourAfterStartup() {
        assertRunsEveryHourStartingAnHourAfterStartup(CheckoutCleanup.class.getName() + ".runOnSchedule");
    }

    @Test
    void endedReservationCleanupShouldRunHourlyStartingAnHourAfterStartup() {
        assertRunsEveryHourStartingAnHourAfterStartup(EndedReservationCleanup.class.getName() + ".runOnSchedule");
    }

    @Test
    void gatewayEventCleanupShouldRunHourlyStartingAnHourAfterStartup() {
        assertRunsEveryHourStartingAnHourAfterStartup(GatewayEventCleanup.class.getName() + ".runOnSchedule");
    }

    @Test
    void riderAssignmentShouldRunEveryFifteenSeconds() {
        assertRunsEvery(RiderAssigner.class.getName() + ".runOnSchedule", Duration.ofSeconds(15));
    }

    @Test
    void confirmedOrderBacklogShouldBeCheckedEveryMinute() {
        assertRunsEvery(ConfirmedOrderBacklog.class.getName() + ".runOnSchedule", Duration.ofMinutes(1));
    }

    @Test
    void metricsShouldListConfirmedOrderGauges() throws Exception {
        String accessToken = adminAccessToken("binay+order-metrics@example.com");

        for (String meter : List.of("stuck", "oldest.age")) {
            mockMvc.perform(get("/actuator/metrics/ordering.orders.confirmed." + meter)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
                    .andExpect(status().isOk());
        }
    }

    @Test
    void emailOutboxShouldBeSentOnConfiguredSchedule() {
        assertRunsEvery(EmailOutboxSender.class.getName() + ".runOnSchedule", Duration.ofHours(1));
    }

    @Test
    void emailOutboxBacklogShouldBeCheckedEveryThirtySeconds() {
        assertRunsEvery(EmailOutboxBacklog.class.getName() + ".runOnSchedule", Duration.ofSeconds(30));
    }

    @Test
    void reservationExpiryShouldRunEveryThirtySeconds() {
        assertRunsEvery(ReservationExpiry.class.getName() + ".runOnSchedule", Duration.ofSeconds(30));
    }

    @Test
    void refundSenderShouldRunOnConfiguredSchedule() {
        assertRunsEvery(RefundSender.class.getName() + ".runOnSchedule", Duration.ofHours(1));
    }

    @Test
    void emailSenderWhenSmtpNotChosenShouldLogEmails() {
        assertThat(context.getBean("emailSender")).isInstanceOf(LoggingEmailSender.class);
    }

    @Test
    void healthWhenMailServerIsDownShouldStayUp() {
        assertThat(context.getBeanNamesForType(MailHealthIndicator.class)).isEmpty();
    }

    @Test
    void metricsShouldListEmailOutboxCountersAndGauges() throws Exception {
        String accessToken = adminAccessToken("binay+metrics@example.com");

        mockMvc.perform(get("/actuator/metrics/notification.email.outbox.given.up")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.availableTags[0].tag").value("reason"))
                .andExpect(jsonPath("$.availableTags[0].values",
                        containsInAnyOrder("rejected", "no-attempts-left")));
        for (String meter : List.of("sent", "retries", "pauses", "waiting", "waiting.oldest.age")) {
            mockMvc.perform(get("/actuator/metrics/notification.email.outbox." + meter)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
                    .andExpect(status().isOk());
        }
    }

    @Test
    void registerShouldWorkThroughWiredIdentityModule() {
        Result<TokenPair, AuthenticationFailure> result = authenticationService.register(
                new RegisterAccountCommand("binay@example.com", "long-enough", "Binay", ClientInfo.unknown()));

        assertThat(result.isSuccess()).isTrue();
        String accessToken = result.fold(TokenPair::accessToken, failure -> "");
        assertThat(accessToken).isNotBlank();
    }

    @Test
    void eventPublisherShouldWriteToOutbox() {
        assertThat(domainEventPublisher).isInstanceOf(OutboxEventPublisher.class);
    }

    @Test
    void outboxRelayShouldRunOnConfiguredSchedule() {
        assertRunsEvery(OutboxRelay.class.getName() + ".runOnSchedule", Duration.ofMillis(100));
    }

    @Test
    void outboxBacklogShouldBeCheckedEveryThirtySeconds() {
        assertRunsEvery(OutboxBacklog.class.getName() + ".runOnSchedule", Duration.ofSeconds(30));
    }

    @Test
    void outboxCleanupShouldRunHourlyStartingAnHourAfterStartup() {
        assertRunsEveryHourStartingAnHourAfterStartup(OutboxCleanup.class.getName() + ".runOnSchedule");
    }

    @Test
    void metricsShouldListOutboxCountersAndGauges() throws Exception {
        String accessToken = adminAccessToken("binay+outbox-metrics@example.com");

        for (String meter : List.of("published", "send.failures", "given.up", "pauses", "waiting",
                "waiting.oldest.age")) {
            mockMvc.perform(get("/actuator/metrics/messaging.outbox." + meter)
                            .header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
                    .andExpect(status().isOk());
        }
    }

    private void assertRunsEveryHourStartingAnHourAfterStartup(String scheduledMethod) {
        assertRunsEvery(scheduledMethod, Duration.ofHours(1));
    }

    /** The first run comes one interval after startup, so a starting instance is not busy with jobs at once. */
    private void assertRunsEvery(String scheduledMethod, Duration interval) {
        List<Task> tasks = context.getBeansOfType(ScheduledTaskHolder.class).values().stream()
                .flatMap(holder -> holder.getScheduledTasks().stream())
                .map(ScheduledTask::getTask)
                .filter(task -> task.getRunnable().toString().equals(scheduledMethod))
                .toList();

        assertThat(tasks).as(scheduledMethod).singleElement().isInstanceOfSatisfying(FixedDelayTask.class, task -> {
            assertThat(task.getIntervalDuration()).isEqualTo(interval);
            assertThat(task.getInitialDelayDuration()).isEqualTo(interval);
        });
    }

    private String registerAndGetAccessToken(String email) {
        Result<TokenPair, AuthenticationFailure> result = authenticationService.register(
                new RegisterAccountCommand(email, "long-enough", "Binay", ClientInfo.unknown()));
        assertThat(result.isSuccess()).isTrue();
        return result.fold(TokenPair::accessToken, failure -> "");
    }

    /** No endpoint grants roles yet, so the role is added in the database and the account logs in again. */
    private String adminAccessToken(String email) {
        String accountId = jwtDecoder.decode(registerAndGetAccessToken(email)).getSubject();
        jdbc.update("INSERT INTO identity.account_roles (account_id, role) VALUES (?, 'PLATFORM_ADMIN')",
                UUID.fromString(accountId));
        Result<TokenPair, AuthenticationFailure> result = authenticationService.login(
                new LoginCommand(email, "long-enough", ClientInfo.unknown()));
        assertThat(result.isSuccess()).isTrue();
        return result.fold(TokenPair::accessToken, failure -> "");
    }
}