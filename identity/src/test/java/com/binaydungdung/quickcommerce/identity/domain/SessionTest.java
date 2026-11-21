package com.binaydungdung.quickcommerce.identity.domain;

import com.binaydungdung.quickcommerce.identity.api.AccountId;
import com.binaydungdung.quickcommerce.identity.api.ClientInfo;
import com.binaydungdung.quickcommerce.identity.api.SessionId;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class SessionTest {

    private static final Instant NOW = Instant.parse("2026-11-21T10:00:00Z");

    @Test
    void newSessionIsActiveAndRecordsTheClient() {
        Session session = Session.start(AccountId.newId(), new ClientInfo(" Firefox/132 ", "2001:db8::1"), NOW);

        assertThat(session.isActive()).isTrue();
        assertThat(session.userAgent()).isEqualTo("Firefox/132");
        assertThat(session.ipAddress()).isEqualTo("2001:db8::1");
        assertThat(session.createdAt()).isEqualTo(NOW);
        assertThat(session.lastUsedAt()).isEqualTo(NOW);
        assertThat(session.revokedAt()).isNull();
    }

    @Test
    void overlongUserAgentIsCutToTheColumnLimit() {
        Session session = Session.start(AccountId.newId(), new ClientInfo("x".repeat(2000), null), NOW);

        assertThat(session.userAgent()).hasSize(Session.MAX_USER_AGENT_LENGTH);
    }

    @Test
    void missingOrBlankClientDetailsAreStoredAsNull() {
        Session noClient = Session.start(AccountId.newId(), null, NOW);
        Session blank = Session.start(AccountId.newId(), new ClientInfo("  ", ""), NOW);

        assertThat(noClient.userAgent()).isNull();
        assertThat(noClient.ipAddress()).isNull();
        assertThat(blank.userAgent()).isNull();
        assertThat(blank.ipAddress()).isNull();
    }

    @Test
    void sessionWithRevokedAtIsNotActive() {
        Session session = Session.reconstitute(SessionId.newId(), AccountId.newId(),
                null, null, NOW, NOW, NOW.plusSeconds(60));

        assertThat(session.isActive()).isFalse();
    }
}