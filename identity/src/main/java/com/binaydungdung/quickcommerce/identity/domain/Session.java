package com.binaydungdung.quickcommerce.identity.domain;

import com.binaydungdung.quickcommerce.identity.api.AccountId;
import com.binaydungdung.quickcommerce.identity.api.ClientInfo;
import com.binaydungdung.quickcommerce.identity.api.SessionId;

import java.time.Instant;
import java.util.Objects;

public final class Session {

    static final int MAX_USER_AGENT_LENGTH = 512;
    static final int MAX_IP_ADDRESS_LENGTH = 45;

    private final SessionId id;
    private final AccountId accountId;
    private final String userAgent;
    private final String ipAddress;
    private final Instant createdAt;
    private final Instant lastUsedAt;
    private final Instant revokedAt;

    private Session(SessionId id, AccountId accountId, String userAgent, String ipAddress,
                    Instant createdAt, Instant lastUsedAt, Instant revokedAt) {
        this.id = Objects.requireNonNull(id, "id must not be null");
        this.accountId = Objects.requireNonNull(accountId, "accountId must not be null");
        this.userAgent = truncate(userAgent, MAX_USER_AGENT_LENGTH);
        this.ipAddress = truncate(ipAddress, MAX_IP_ADDRESS_LENGTH);
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt must not be null");
        this.lastUsedAt = Objects.requireNonNull(lastUsedAt, "lastUsedAt must not be null");
        this.revokedAt = revokedAt;
    }

    public static Session start(AccountId accountId, ClientInfo client, Instant now) {
        ClientInfo info = client == null ? ClientInfo.unknown() : client;
        return new Session(SessionId.newId(), accountId, info.userAgent(), info.ipAddress(), now, now, null);
    }

    public static Session reconstitute(SessionId id, AccountId accountId, String userAgent, String ipAddress,
                                       Instant createdAt, Instant lastUsedAt, Instant revokedAt) {
        return new Session(id, accountId, userAgent, ipAddress, createdAt, lastUsedAt, revokedAt);
    }

    public boolean isActive() {
        return revokedAt == null;
    }

    public SessionId id() {
        return id;
    }

    public AccountId accountId() {
        return accountId;
    }

    public String userAgent() {
        return userAgent;
    }

    public String ipAddress() {
        return ipAddress;
    }

    public Instant createdAt() {
        return createdAt;
    }

    public Instant lastUsedAt() {
        return lastUsedAt;
    }

    public Instant revokedAt() {
        return revokedAt;
    }

    private static String truncate(String value, int maxLength) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.length() <= maxLength ? trimmed : trimmed.substring(0, maxLength);
    }
}