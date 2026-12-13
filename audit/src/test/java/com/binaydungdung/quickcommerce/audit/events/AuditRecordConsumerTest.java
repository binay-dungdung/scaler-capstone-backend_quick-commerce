package com.binaydungdung.quickcommerce.audit.events;

import com.binaydungdung.quickcommerce.audit.TestAudit;
import com.binaydungdung.quickcommerce.audit.api.AuditRecordDetails;
import com.binaydungdung.quickcommerce.audit.api.AuditSearch;
import com.binaydungdung.quickcommerce.audit.api.AuditService;
import com.binaydungdung.quickcommerce.messaging.api.EventHeaders;
import com.binaydungdung.quickcommerce.messaging.services.EventJson;
import com.binaydungdung.quickcommerce.messaging.testing.TestTopics;
import com.binaydungdung.quickcommerce.shared.audit.AuditRecorded;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.internals.RecordHeader;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import static com.binaydungdung.quickcommerce.messaging.testing.Eventually.eventually;
import static org.assertj.core.api.Assertions.assertThat;

/** The consumer reading real messages from the test broker, as the outbox relay sends them. */
@SpringBootTest
class AuditRecordConsumerTest {

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        TestAudit.register(registry);
    }

    @Autowired
    private AuditService auditService;
    @Autowired
    private EventJson eventJson;

    private final UUID binay = UUID.randomUUID();

    @Test
    void onAuditRecordShouldStoreRecordOnceWhenSentTwice() {
        AuditRecorded record = TestAudit.record(binay, "order.status-changed", TestAudit.NOW);

        send(record, "AuditRecorded");
        send(record, "AuditRecorded");

        eventually(() -> assertThat(storedBy(binay)).extracting(AuditRecordDetails::id)
                .containsExactly(record.eventId()));
        AuditRecorded later = TestAudit.record(binay, "order.status-changed", TestAudit.NOW.plusSeconds(1));
        send(later, "AuditRecorded");
        eventually(() -> assertThat(storedBy(binay)).hasSize(2));
    }

    @Test
    void onAuditRecordWhenOtherEventTypeShouldSkipIt() {
        AuditRecorded record = TestAudit.record(binay, "order.status-changed", TestAudit.NOW);
        send(record, "SomethingElse");
        AuditRecorded marker = TestAudit.record(binay, "order.status-changed", TestAudit.NOW.plusSeconds(1));
        send(marker, "AuditRecorded");

        eventually(() -> assertThat(storedBy(binay)).extracting(AuditRecordDetails::id)
                .containsExactly(marker.eventId()));
    }

    private List<AuditRecordDetails> storedBy(UUID actorId) {
        return auditService.search(new AuditSearch(actorId, null, null, null, null, null, null, 10)).records();
    }

    private void send(AuditRecorded record, String eventType) {
        ProducerRecord<String, String> message = new ProducerRecord<>(AuditRecorded.TOPIC, record.key(),
                eventJson.write(record));
        message.headers().add(new RecordHeader(EventHeaders.EVENT_TYPE, eventType.getBytes(StandardCharsets.UTF_8)));
        TestTopics.send(message);
    }
}
