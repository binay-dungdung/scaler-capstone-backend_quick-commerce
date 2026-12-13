package com.binaydungdung.quickcommerce.identity.api.registration;

import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.shared.domain.events.DomainEvent;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** email is null for an account signed up with a mobile number alone. Keyed by account. */
public record AccountRegistered(
        UUID eventId,
        Instant occurredAt,
        UUID correlationId,
        Optional<UUID> causationId,
        AccountId accountId,
        String email,
        String displayName
) implements DomainEvent {

    public static final String TOPIC = "identity.account-events";

    public static AccountRegistered of(AccountId accountId, String email, String displayName, Instant occurredAt) {
        return new AccountRegistered(
                UUID.randomUUID(), occurredAt, UUID.randomUUID(), Optional.empty(), accountId, email, displayName);
    }

    @Override
    public String topic() {
        return TOPIC;
    }

    @Override
    public String key() {
        return accountId.value().toString();
    }
}
