package com.binaydungdung.quickcommerce.payment.services;

import com.binaydungdung.quickcommerce.payment.TestPayments;
import com.binaydungdung.quickcommerce.payment.configs.PaymentConfiguration;
import com.binaydungdung.quickcommerce.payment.gateways.PaymentGateway;
import com.binaydungdung.quickcommerce.shared.testing.MovableClock;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;

import static com.binaydungdung.quickcommerce.payment.TestPayments.NOW;
import static org.assertj.core.api.Assertions.assertThat;

/** Batches of 2, so that the cleanup has to go round more than once. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({DefaultPaymentService.class, DefaultRefundService.class, PaymentConfiguration.class,
        RecordingPaymentListener.class})
@TestPropertySource(properties = "payment.gateway-event-cleanup.batch-size=2")
class GatewayEventCleanupTest {

    @MockitoBean
    private PaymentGateway gateway;
    @Autowired
    private GatewayEventCleanup cleanup;
    @Autowired
    private MovableClock clock;
    @Autowired
    private JdbcTemplate jdbc;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        TestPayments.registerDatabase(registry);
    }

    @BeforeEach
    void setUp() {
        clock.moveTo(NOW);
        jdbc.update("DELETE FROM payment.gateway_events");
    }

    @Test
    void deleteOldWhenReceivedOverThirtyDaysAgoShouldDelete() {
        addEvent("RAZORPAY", "evt_old_1", NOW.minus(Duration.ofDays(31)));
        addEvent("RAZORPAY", "evt_old_2", NOW.minus(Duration.ofDays(40)));
        addEvent("STRIPE", "evt_old_3", NOW.minus(Duration.ofDays(30)).minusSeconds(1));
        addEvent("STRIPE", "evt_recent", NOW.minus(Duration.ofDays(29)));

        assertThat(cleanup.deleteOld()).isEqualTo(3);

        assertThat(jdbc.queryForList("SELECT event_id FROM payment.gateway_events", String.class))
                .containsExactly("evt_recent");
        assertThat(cleanup.deleteOld()).isZero();
    }

    private void addEvent(String gatewayName, String eventId, Instant receivedAt) {
        jdbc.update("""
                INSERT INTO payment.gateway_events (gateway, event_id, event_type, received_at)
                VALUES (?, ?, 'payment.captured', ?)""", gatewayName, eventId, Timestamp.from(receivedAt));
    }
}
