package com.binaydungdung.quickcommerce.shared.audit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AuditRecordedTest {

    private static final Instant NOW = Instant.parse("2026-12-12T10:00:00Z");
    private static final UUID BINAY = UUID.fromString("4c2f8d61-0b6e-4a8e-9a57-2f0d3c8b1e01");
    private static final AuditTarget ORDER = AuditTarget.of("order", UUID.fromString(
            "9d8c7b6a-5f4e-4d3c-8b2a-1f0e9d8c7b6a"));

    @AfterEach
    void clearRequest() {
        RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void ofWhenSignedInRequestShouldTakeActorIpAndUserAgentFromRequest() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("203.0.113.7");
        request.addHeader(HttpHeaders.USER_AGENT, "QuickCommerce-Android/3.2");
        request.setUserPrincipal(BINAY::toString);
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

        AuditRecorded record = AuditRecorded.of("order.status-changed", ORDER, Map.of("to", "PICKING"), NOW);

        assertThat(record.actor()).isEqualTo(AuditActor.account(BINAY));
        assertThat(record.ipAddress()).isEqualTo("203.0.113.7");
        assertThat(record.userAgent()).isEqualTo("QuickCommerce-Android/3.2");
        assertThat(record.occurredAt()).isEqualTo(NOW);
        assertThat(record.details()).containsExactly(Map.entry("to", "PICKING"));
        assertThat(record.correlationId()).isEqualTo(record.eventId());
        assertThat(record.causationId()).isEmpty();
    }

    @Test
    void ofWhenNoRequestShouldBeSystemWithoutIp() {
        AuditRecorded record = AuditRecorded.of("order.status-changed", ORDER, Map.of(), NOW);

        assertThat(record.actor()).isEqualTo(AuditActor.system());
        assertThat(record.ipAddress()).isNull();
        assertThat(record.userAgent()).isNull();
    }

    @Test
    void ofWhenNobodySignedInShouldBeSystemWithRequestIp() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("198.51.100.4");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

        AuditRecorded record = AuditRecorded.of("order.status-changed", ORDER, Map.of(), NOW);

        assertThat(record.actor()).isEqualTo(AuditActor.system());
        assertThat(record.ipAddress()).isEqualTo("198.51.100.4");
    }

    @Test
    void byAccountShouldNameAccountAndCutLongUserAgent() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader(HttpHeaders.USER_AGENT, "x".repeat(500));
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

        AuditRecorded record = AuditRecorded.byAccount(BINAY, "account.logged-in",
                AuditTarget.of("account", BINAY), Map.of("method", "password"), NOW);

        assertThat(record.actor()).isEqualTo(AuditActor.account(BINAY));
        assertThat(record.userAgent()).hasSize(RequestOrigin.MAX_USER_AGENT_LENGTH);
    }

    @Test
    void ofShouldLeaveOutNullDetailsAndSortTheRest() {
        Map<String, String> details = new HashMap<>();
        details.put("to", "PICKING");
        details.put("from", "CONFIRMED");
        details.put("reason", null);

        AuditRecorded record = AuditRecorded.of("order.status-changed", ORDER, details, NOW);

        assertThat(record.details()).containsExactly(Map.entry("from", "CONFIRMED"), Map.entry("to", "PICKING"));
    }

    @Test
    void keyAndTopicShouldBeTargetAndAuditTopic() {
        AuditRecorded record = AuditRecorded.of("order.status-changed", ORDER, Map.of(), NOW);

        assertThat(record.key()).isEqualTo("order:9d8c7b6a-5f4e-4d3c-8b2a-1f0e9d8c7b6a");
        assertThat(record.topic()).isEqualTo("audit.records");
    }

    @Test
    void ofWhenActionIsNotTypeAndVerbShouldThrowException() {
        assertThatThrownBy(() -> AuditRecorded.of("statusChanged", ORDER, Map.of(), NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AuditRecorded.of("Order.status-changed", ORDER, Map.of(), NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AuditRecorded.of("order." + "x".repeat(60), ORDER, Map.of(), NOW))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void ofWhenDetailsAreTooManyOrTooLongShouldThrowException() {
        Map<String, String> many = new HashMap<>();
        for (int i = 0; i <= AuditRecorded.MAX_DETAILS; i++) {
            many.put("key" + i, "value");
        }
        assertThatThrownBy(() -> AuditRecorded.of("order.status-changed", ORDER, many, NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AuditRecorded.of("order.status-changed", ORDER,
                Map.of("note", "x".repeat(AuditRecorded.MAX_DETAIL_VALUE_LENGTH + 1)), NOW))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AuditRecorded.of("order.status-changed", ORDER, Map.of("Bad-Key", "x"), NOW))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void auditTargetOfWhenTypeOrIdIsWrongShouldThrowException() {
        assertThat(AuditTarget.of("dead-letter", "abc")).isEqualTo(new AuditTarget("dead-letter", "abc"));
        assertThatThrownBy(() -> AuditTarget.of("Order", "abc")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AuditTarget.of("order", " ")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> AuditTarget.of("order", "x".repeat(101)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void auditActorWhenAccountWithoutIdOrSystemWithIdShouldThrowException() {
        assertThatThrownBy(() -> new AuditActor(AuditActor.Type.ACCOUNT, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AuditActor(AuditActor.Type.SYSTEM, BINAY))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
