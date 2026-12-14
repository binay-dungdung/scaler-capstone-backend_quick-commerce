package com.binaydungdung.quickcommerce.messaging;

import com.binaydungdung.quickcommerce.catalog.api.ProductChanged;
import com.binaydungdung.quickcommerce.delivery.api.DeliveryStatusChanged;
import com.binaydungdung.quickcommerce.delivery.api.RiderLocationRecorded;
import com.binaydungdung.quickcommerce.identity.api.registration.AccountRegistered;
import com.binaydungdung.quickcommerce.inventory.api.InStockChanged;
import com.binaydungdung.quickcommerce.messaging.api.EventHeaders;
import com.binaydungdung.quickcommerce.messaging.testing.TestTopics;
import com.binaydungdung.quickcommerce.ordering.api.OrderStatusChanged;
import com.binaydungdung.quickcommerce.payment.api.RefundCompleted;
import com.binaydungdung.quickcommerce.shared.audit.AuditRecorded;
import com.binaydungdung.quickcommerce.support.ServerTestBase;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.admin.TopicDescription;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaAdmin;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static com.binaydungdung.quickcommerce.messaging.testing.Eventually.eventually;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Events through the whole app and a real broker: from the outbox to a topic, in the trace of the request that
 * caused them, and a message no consumer can read going to the dead letters, where an admin can see it and send it
 * again.
 */
class EventFlowApiTest extends ServerTestBase {

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private KafkaAdmin kafkaAdmin;
    @Autowired
    private ObjectMapper json;
    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void appShouldCreateEveryTopicWithConfiguredPartitions() {
        Map<String, TopicDescription> topics = kafkaAdmin.describeTopics(AccountRegistered.TOPIC,
                OrderStatusChanged.TOPIC, RefundCompleted.TOPIC, DeliveryStatusChanged.TOPIC,
                RiderLocationRecorded.TOPIC, ProductChanged.TOPIC, InStockChanged.TOPIC, AuditRecorded.TOPIC);

        assertThat(topics).hasSize(8);
        assertThat(topics.values()).allSatisfy(topic -> assertThat(topic.partitions()).hasSize(3));
    }

    @Test
    void registerShouldPublishAccountRegisteredWithHeaders() throws Exception {
        String email = "binay+" + UUID.randomUUID() + "@example.com";

        register(email, "correct horse battery staple", "Binay");

        List<ConsumerRecord<String, String>> found = TestTopics.read(AccountRegistered.TOPIC,
                record -> record.value().contains(email));
        assertThat(found).hasSize(1);
        ConsumerRecord<String, String> record = found.get(0);
        JsonNode event = json.readTree(record.value());
        assertThat(record.key()).isEqualTo(event.get("accountId").asText());
        assertThat(event.get("displayName").asText()).isEqualTo("Binay");
        assertThat(EventHeaders.read(record.headers(), EventHeaders.EVENT_TYPE)).contains("AccountRegistered");
        assertThat(EventHeaders.read(record.headers(), EventHeaders.EVENT_ID))
                .contains(event.get("eventId").asText());
        assertThat(EventHeaders.read(record.headers(), EventHeaders.CORRELATION_ID))
                .contains(event.get("correlationId").asText());
        assertThat(EventHeaders.read(record.headers(), EventHeaders.OCCURRED_AT)).isPresent();
    }

    @Test
    void eventShouldReachKafkaInTraceOfRequestThatCausedIt() throws Exception {
        String email = "binay+" + UUID.randomUUID() + "@example.com";
        String traceId = UUID.randomUUID().toString().replace("-", "");
        String token = registrationToken(email, "correct horse battery staple", "Binay");

        mockMvc.perform(post("/api/v1/auth/register/confirm")
                        .header("traceparent", "00-" + traceId + "-00f067aa0ba902b7-01")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(confirmRegistrationJson(token)))
                .andExpect(status().isCreated());

        List<ConsumerRecord<String, String>> found = TestTopics.read(AccountRegistered.TOPIC,
                record -> record.value().contains(email));
        assertThat(found).hasSize(1);
        String eventId = EventHeaders.read(found.get(0).headers(), EventHeaders.EVENT_ID).orElseThrow();
        assertThat(jdbc.queryForObject("SELECT trace_parent FROM messaging.outbox_events WHERE id = ?",
                String.class, UUID.fromString(eventId))).startsWith("00-" + traceId + "-");
        assertThat(EventHeaders.read(found.get(0).headers(), "traceparent")).hasValueSatisfying(traceParent ->
                assertThat(traceParent).startsWith("00-" + traceId + "-"));
    }

    @Test
    void unreadableEventShouldBecomeDeadLetterThatAdminCanReplayOnce() throws Exception {
        UUID eventId = UUID.randomUUID();
        ProducerRecord<String, String> broken = new ProducerRecord<>(OrderStatusChanged.TOPIC,
                UUID.randomUUID().toString(), "{not json");
        broken.headers().add(new RecordHeader(EventHeaders.EVENT_ID,
                eventId.toString().getBytes(StandardCharsets.UTF_8)));
        broken.headers().add(new RecordHeader(EventHeaders.EVENT_TYPE,
                "OrderStatusChanged".getBytes(StandardCharsets.UTF_8)));

        TestTopics.send(broken);

        AtomicReference<String> deadLetterId = new AtomicReference<>();
        eventually(() -> {
            String body = mockMvc.perform(get("/api/v1/admin/dead-letters").param("size", "50")
                            .with(PLATFORM_ADMIN))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            JsonNode match = null;
            for (JsonNode deadLetter : json.readTree(body).get("deadLetters")) {
                if (deadLetter.get("eventId").asText().equals(eventId.toString())) {
                    match = deadLetter;
                }
            }
            assertThat(match).isNotNull();
            deadLetterId.set(match.get("id").asText());
        });

        mockMvc.perform(get("/api/v1/admin/dead-letters/{id}", deadLetterId.get()).with(PLATFORM_ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.consumer").value("order-emails"))
                .andExpect(jsonPath("$.topic").value(OrderStatusChanged.TOPIC))
                .andExpect(jsonPath("$.eventType").value("OrderStatusChanged"))
                .andExpect(jsonPath("$.payload").value("{not json"))
                .andExpect(jsonPath("$.replayedAt").doesNotExist());
        mockMvc.perform(post("/api/v1/admin/dead-letters/{id}/replay", deadLetterId.get()).with(PLATFORM_ADMIN))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.replayedAt").exists())
                .andExpect(jsonPath("$.replayedBy").value("4c2f8d61-0b6e-4a8e-9a57-2f0d3c8b1e01"));
        mockMvc.perform(post("/api/v1/admin/dead-letters/{id}/replay", deadLetterId.get()).with(PLATFORM_ADMIN))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DEAD_LETTER_ALREADY_REPLAYED"));
        mockMvc.perform(post("/api/v1/admin/dead-letters/{id}/replay", UUID.randomUUID()).with(PLATFORM_ADMIN))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("DEAD_LETTER_NOT_FOUND"));
    }

    @Test
    void deadLettersWhenCallerIsNotAdminShouldReturn403() throws Exception {
        mockMvc.perform(get("/api/v1/admin/dead-letters").with(user(UUID.randomUUID().toString()).roles("CUSTOMER")))
                .andExpect(status().isForbidden());
    }
}
