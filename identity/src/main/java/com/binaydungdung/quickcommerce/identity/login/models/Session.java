package com.binaydungdung.quickcommerce.identity.login.models;

import com.binaydungdung.quickcommerce.identity.api.login.ClientInfo;
import com.binaydungdung.quickcommerce.shared.persistence.NewEntityTracking;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(schema = "identity", name = "sessions")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Session extends NewEntityTracking {

    static final int MAX_USER_AGENT_LENGTH = 512;
    static final int MAX_IP_ADDRESS_LENGTH = 45;

    @Id
    private UUID id;

    @Column(name = "account_id", nullable = false, updatable = false)
    private UUID accountId;

    @Column(name = "user_agent", length = MAX_USER_AGENT_LENGTH)
    private String userAgent;

    @Column(name = "ip_address", length = MAX_IP_ADDRESS_LENGTH)
    private String ipAddress;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "last_used_at", nullable = false)
    private Instant lastUsedAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    private Session(UUID id, UUID accountId, String userAgent, String ipAddress, Instant now) {
        this.id = Objects.requireNonNull(id, "id must not be null");
        this.accountId = Objects.requireNonNull(accountId, "accountId must not be null");
        this.userAgent = truncate(userAgent, MAX_USER_AGENT_LENGTH);
        this.ipAddress = truncate(ipAddress, MAX_IP_ADDRESS_LENGTH);
        this.createdAt = Objects.requireNonNull(now, "now must not be null");
        this.lastUsedAt = now;
    }

    public static Session start(UUID accountId, ClientInfo client, Instant now) {
        ClientInfo info = client == null ? ClientInfo.unknown() : client;
        return new Session(UUID.randomUUID(), accountId, info.userAgent(), info.ipAddress(), now);
    }

    public boolean isActive() {
        return revokedAt == null;
    }

    private static String truncate(String value, int maxLength) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.length() <= maxLength ? trimmed : trimmed.substring(0, maxLength);
    }
}