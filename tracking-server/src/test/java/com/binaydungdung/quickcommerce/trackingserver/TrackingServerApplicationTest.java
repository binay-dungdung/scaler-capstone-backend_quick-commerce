package com.binaydungdung.quickcommerce.trackingserver;

import com.binaydungdung.quickcommerce.delivery.api.DeliveryStatus;
import com.binaydungdung.quickcommerce.delivery.api.DeliveryStatusChanged;
import com.binaydungdung.quickcommerce.delivery.controllers.OrderDeliveryController;
import com.binaydungdung.quickcommerce.delivery.controllers.RiderController;
import com.binaydungdung.quickcommerce.delivery.controllers.RiderLocationController;
import com.binaydungdung.quickcommerce.delivery.events.RiderLocationConsumer;
import com.binaydungdung.quickcommerce.delivery.services.RiderAssigner;
import com.binaydungdung.quickcommerce.identity.testing.TestAccessTokens;
import com.binaydungdung.quickcommerce.identity.token.services.JwtSigningKeys;
import com.binaydungdung.quickcommerce.liveupdates.controllers.OrderUpdatesController;
import com.binaydungdung.quickcommerce.liveupdates.controllers.RiderUpdatesController;
import com.binaydungdung.quickcommerce.liveupdates.controllers.StoreOrderUpdatesController;
import com.binaydungdung.quickcommerce.liveupdates.events.LiveUpdatesConsumer;
import com.binaydungdung.quickcommerce.liveupdates.services.LiveStreams;
import com.binaydungdung.quickcommerce.messaging.api.EventHeaders;
import com.binaydungdung.quickcommerce.messaging.services.OutboxRelay;
import com.binaydungdung.quickcommerce.messaging.testing.TestKafka;
import com.binaydungdung.quickcommerce.messaging.testing.TestTopics;
import com.binaydungdung.quickcommerce.shared.persistence.FlywayConfiguration;
import com.binaydungdung.quickcommerce.shared.testing.TestPostgres;
import com.binaydungdung.quickcommerce.shared.testing.TestRedis;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.Filter;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.junit.jupiter.api.BeforeEach;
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
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import static com.binaydungdung.quickcommerce.messaging.testing.Eventually.eventually;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The tracking server on its own, with a real database, Redis and Kafka. The database is migrated here as the main
 * server would migrate it, since the tracking server never migrates, and riders and deliveries are written straight
 * to it, as the main server would have left them. Access tokens come from {@link TestAccessTokens}, which stands in
 * for the identity server. Live update streams run here too: they read orders and store operators from the database
 * and follow the event topics with the server's own consumer group. Streams are opened with a MockMvc of the test's
 * own, without Spring Boot's printing of every response, which reads a stream's headers while a sender thread may be
 * writing them. A browser app on http://localhost:5173 may call it, as on the main server.
 */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "management.server.port=",
        "spring.flyway.enabled=true",
        "messaging.retry.attempts=2",
        "messaging.retry.first-delay=PT0.2S",
        "messaging.retry.max-delay=PT1S",
        "cors.allowed-origins=http://localhost:5173"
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
    @Autowired
    private WebApplicationContext webContext;
    @Autowired
    private LiveStreams streams;
    @Autowired
    private ObjectMapper json;
    private MockMvc streamMvc;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        TestPostgres.register(registry, "messaging", "notification", "identity", "storenetwork", "ordering",
                "delivery");
        TestRedis.register(registry);
        TestKafka.register(registry);
        TestAccessTokens.register(registry);
    }

    @BeforeEach
    void setUp() {
        streamMvc = MockMvcBuilders.webAppContextSetup(webContext)
                .addFilters(webContext.getBean("springSecurityFilterChain", Filter.class))
                .build();
        eventually(() -> assertThat(streams.isReady()).isTrue());
    }

    @Test
    void contextShouldRunLiveTrackingButNotTheRestOfTheApp() {
        assertThat(context.getBeansOfType(RiderLocationController.class)).hasSize(1);
        assertThat(context.getBeansOfType(OrderDeliveryController.class)).hasSize(1);
        assertThat(context.getBeansOfType(RiderLocationConsumer.class)).hasSize(1);
        assertThat(context.getBeansOfType(LiveStreams.class)).hasSize(1);
        assertThat(context.getBeansOfType(LiveUpdatesConsumer.class)).hasSize(1);
        assertThat(context.getBeansOfType(OrderUpdatesController.class)).hasSize(1);
        assertThat(context.getBeansOfType(RiderUpdatesController.class)).hasSize(1);
        assertThat(context.getBeansOfType(StoreOrderUpdatesController.class)).hasSize(1);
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
    void riderUpdatesWhenDeliveryEventArrivesShouldReachRidersStream() throws Exception {
        UUID customer = UUID.randomUUID();
        UUID rider = addRider("ON_DELIVERY");
        UUID order = addPickedUpDelivery(customer, rider);

        MvcResult stream = streamMvc.perform(get(RiderUpdatesController.PATH).with(caller(rider, "RIDER")))
                .andExpect(request().asyncStarted())
                .andReturn();
        eventually(() -> assertThat(stream.getResponse().getContentAsString())
                .contains("event:current-delivery\ndata:{\"delivery\":{\"orderId\":\"" + order + "\"")
                .contains("\"status\":\"PICKED_UP\""));

        Instant now = Instant.now();
        DeliveryStatusChanged delivered = new DeliveryStatusChanged(UUID.randomUUID(), now, order, Optional.empty(),
                order, UUID.randomUUID(), customer, DeliveryStatus.DELIVERED, rider, null, now, now, now, now, 1);
        ProducerRecord<String, String> record = new ProducerRecord<>(DeliveryStatusChanged.TOPIC, order.toString(),
                json.writeValueAsString(delivered));
        record.headers().add(new RecordHeader(EventHeaders.EVENT_TYPE,
                "DeliveryStatusChanged".getBytes(StandardCharsets.UTF_8)));
        TestTopics.send(record);

        eventually(() -> assertThat(stream.getResponse().getContentAsString())
                .endsWith("event:current-delivery\ndata:{\"delivery\":null}\n\n"));
    }

    @Test
    void orderUpdatesWhenOrderIsUnknownShouldReturn404() throws Exception {
        mockMvc.perform(get(OrderUpdatesController.PATH, UUID.randomUUID()).with(caller(UUID.randomUUID(), "CUSTOMER"))
                        .accept(MediaType.TEXT_EVENT_STREAM))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("ORDER_NOT_FOUND"));
    }

    @Test
    void storeOrderUpdatesWhenCallerDoesNotRunStoreShouldReturn403() throws Exception {
        mockMvc.perform(get(StoreOrderUpdatesController.PATH).param("storeId", UUID.randomUUID().toString())
                        .with(caller(UUID.randomUUID(), "STORE_OPERATOR"))
                        .accept(MediaType.TEXT_EVENT_STREAM))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("STORE_NOT_RUN_BY_CALLER"));
        mockMvc.perform(get(StoreOrderUpdatesController.PATH).param("storeId", UUID.randomUUID().toString())
                        .with(caller(UUID.randomUUID(), "CUSTOMER")))
                .andExpect(status().isForbidden());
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

    @Test
    void preflightWhenBrowserAppFollowsOrderShouldAllowTokenAndLastEventId() throws Exception {
        mockMvc.perform(options(OrderUpdatesController.PATH, UUID.randomUUID())
                        .header(HttpHeaders.ORIGIN, "http://localhost:5173")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET")
                        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_HEADERS, "authorization,last-event-id"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:5173"))
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_HEADERS, "authorization, last-event-id"));
        mockMvc.perform(get(OrderUpdatesController.PATH, UUID.randomUUID())
                        .header(HttpHeaders.ORIGIN, "http://localhost:5173"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.ACCESS_CONTROL_ALLOW_ORIGIN, "http://localhost:5173"));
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
