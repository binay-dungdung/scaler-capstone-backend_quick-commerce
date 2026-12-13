package com.binaydungdung.quickcommerce.identity.login.models;

import com.binaydungdung.quickcommerce.identity.api.login.ClientInfo;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class SessionTest {

    private static final Instant NOW = Instant.parse("2026-11-21T10:00:00Z");

    @Test
    void startShouldBeActiveAndRecordClient() {
        Session session = Session.start(UUID.randomUUID(), new ClientInfo(" Firefox/132 ", "2001:db8::1"), NOW);

        assertThat(session.isActive()).isTrue();
        assertThat(session.getUserAgent()).isEqualTo("Firefox/132");
        assertThat(session.getIpAddress()).isEqualTo("2001:db8::1");
        assertThat(session.getCreatedAt()).isEqualTo(NOW);
        assertThat(session.getLastUsedAt()).isEqualTo(NOW);
        assertThat(session.getRevokedAt()).isNull();
    }

    @Test
    void startWhenUserAgentIsTooLongShouldCutToColumnLimit() {
        Session session = Session.start(UUID.randomUUID(), new ClientInfo("x".repeat(2000), null), NOW);

        assertThat(session.getUserAgent()).hasSize(Session.MAX_USER_AGENT_LENGTH);
    }

    @Test
    void startWhenClientDetailsMissingOrBlankShouldStoreNull() {
        Session noClient = Session.start(UUID.randomUUID(), null, NOW);
        Session blank = Session.start(UUID.randomUUID(), new ClientInfo("  ", ""), NOW);

        assertThat(noClient.getUserAgent()).isNull();
        assertThat(noClient.getIpAddress()).isNull();
        assertThat(blank.getUserAgent()).isNull();
        assertThat(blank.getIpAddress()).isNull();
    }

}