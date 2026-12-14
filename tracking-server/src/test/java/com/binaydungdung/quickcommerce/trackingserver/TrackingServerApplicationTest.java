package com.binaydungdung.quickcommerce.trackingserver;

import com.binaydungdung.quickcommerce.delivery.controllers.OrderDeliveryController;
import com.binaydungdung.quickcommerce.delivery.controllers.RiderController;
import com.binaydungdung.quickcommerce.delivery.controllers.RiderLocationController;
import com.binaydungdung.quickcommerce.delivery.events.RiderLocationConsumer;
import com.binaydungdung.quickcommerce.delivery.services.RiderAssigner;
import com.binaydungdung.quickcommerce.identity.testing.TestAccessTokens;
import com.binaydungdung.quickcommerce.identity.token.services.JwtSigningKeys;
import com.binaydungdung.quickcommerce.messaging.services.OutboxRelay;
import com.binaydungdung.quickcommerce.messaging.testing.TestKafka;
import com.binaydungdung.quickcommerce.shared.persistence.FlywayConfiguration;
import com.binaydungdung.quickcommerce.shared.testing.TestPostgres;
import com.binaydungdung.quickcommerce.shared.testing.TestRedis;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

import static com.binaydungdung.quickcommerce.messaging.testing.Eventually.eventually;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The tracking server on its own, with a real database, Redis and Kafka. The database is migrated here as the main
 * server would migrate it, since the tracking server never migrates, and riders and deliveries are written straight
 * to it, as the main server would have left them. Access tokens come from {@link TestAccessTokens}, which stands in
 * for the identity server.
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "management.server.port=",
        "spring.flyway.enabled=true",
        "messaging.retry.attempts=2",
        "messaging.retry.first-delay=PT0.2S",
        "messaging.retry.max-delay=PT1S"
})
@Import(FlywayConfiguration.class)
class TrackingServerApplicationTest {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ApplicationContext context;
    @Autowired
    private StringRedisTemplate redis;
    @Autowired
    private JdbcTemplate jdbc;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        TestPostgres.register(registry, "messaging", "notification", "identity", "delivery");
        TestRedis.register(registry);
        TestKafka.register(registry);
        TestAccessTokens.register(registry);
    }

    @Test
    void contextShouldRunLiveTrackingButNotTheRestOfTheApp() {
        assertThat(context.getBeansOfType(RiderLocationController.class)).hasSize(1);
        assertThat(context.getBeansOfType(OrderDeliveryController.class)).hasSize(1);
        assertThat(context.getBeansOfType(RiderLocationConsumer.class)).hasSize(1);
        assertThat(context.getBeansOfType(RiderController.class)).isEmpty();
        assertThat(context.getBeansOfType(RiderAssigner.class)).isEmpty();
        assertThat(context.getBeansOfType(OutboxRelay.class)).isEmpty();
        assertThat(context.getBeansOfType(JwtSigningKeys.class)).isEmpty();
    }

    @Test
    void trackDeliveryWhenRiderSaysWhereTheyAreShouldShowCustomerTheLastPoint() throws Exception {
        UUID customer = UUID.randomUUID();
        UUID rider = addRider("ON_DELIVERY");
        UUID order = addPickedUpDelivery(customer, rider);

        mockMvc.perform(location(12.9716, 77.5946).with(caller(rider, "RIDER")))
                .andExpect(status().isNoContent());

        eventually(() -> mockMvc.perform(get(OrderDeliveryController.PATH, order).with(caller(customer, "CUSTOMER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orderId").value(order.toString()))
                .andExpect(jsonPath("$.status").value("PICKED_UP"))
                .andExpect(jsonPath("$.riderLocation.latitude").value(12.9716))
                .andExpect(jsonPath("$.riderLocation.longitude").value(77.5946)));
    }

    @Test
    void trackDeliveryWhenOrderIsSomeoneElsesShouldReturn404() throws Exception {
        UUID order = addPickedUpDelivery(UUID.randomUUID(), addRider("ON_DELIVERY"));

        mockMvc.perform(get(OrderDeliveryController.PATH, order).with(caller(UUID.randomUUID(), "CUSTOMER")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("DELIVERY_NOT_FOUND"));
    }

    @Test
    void recordLocationWhenCallerIsNotAddedToStoreShouldReturn404() throws Exception {
        mockMvc.perform(location(12.9716, 77.5946).with(caller(UUID.randomUUID(), "RIDER")))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RIDER_NOT_FOUND"));
    }

    @Test
    void recordLocationWhenCallerIsNotRiderShouldReturn403() throws Exception {
        mockMvc.perform(location(12.9716, 77.5946).with(caller(UUID.randomUUID(), "CUSTOMER")))
                .andExpect(status().isForbidden());
        mockMvc.perform(location(12.9716, 77.5946))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void recordLocationWhenSessionHasEndedShouldReturn401() throws Exception {
        UUID rider = addRider("AVAILABLE");
        UUID sessionId = TestAccessTokens.activeSession(redis);
        String token = TestAccessTokens.token(rider, sessionId, "RIDER");
        TestAccessTokens.endSession(redis, sessionId);

        mockMvc.perform(location(12.9716, 77.5946).header(HttpHeaders.AUTHORIZATION, "Bearer " + token))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void requestWhenPathBelongsToAnotherServerShouldBeRefused() throws Exception {
        UUID rider = addRider("AVAILABLE");

        mockMvc.perform(get(RiderController.PATH).with(caller(rider, "RIDER")))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/v1/orders").with(caller(UUID.randomUUID(), "CUSTOMER")))
                .andExpect(status().isForbidden());
    }

    private UUID addRider(String status) {
        UUID rider = UUID.randomUUID();
        Timestamp now = Timestamp.from(Instant.now());
        jdbc.update("""
                INSERT INTO delivery.riders (account_id, store_id, status, status_changed_at, added_by, added_at)
                VALUES (?, ?, ?, ?, ?, ?)""", rider, UUID.randomUUID(), status, now, UUID.randomUUID(), now);
        return rider;
    }

    private UUID addPickedUpDelivery(UUID customer, UUID rider) {
        UUID order = UUID.randomUUID();
        Timestamp now = Timestamp.from(Instant.now());
        jdbc.update("""
                INSERT INTO delivery.deliveries
                    (order_id, store_id, customer_id, status, rider_id, packed_at, assigned_at, picked_up_at)
                VALUES (?, ?, ?, 'PICKED_UP', ?, ?, ?, ?)""", order, UUID.randomUUID(), customer, rider, now, now, now);
        return order;
    }

    private static MockHttpServletRequestBuilder location(double latitude, double longitude) {
        return post(RiderLocationController.PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"latitude": %s, "longitude": %s}""".formatted(latitude, longitude));
    }

    private RequestPostProcessor caller(UUID accountId, String role) {
        String token = TestAccessTokens.token(accountId, TestAccessTokens.activeSession(redis), role);
        return request -> {
            request.addHeader(HttpHeaders.AUTHORIZATION, "Bearer " + token);
            return request;
        };
    }
}
