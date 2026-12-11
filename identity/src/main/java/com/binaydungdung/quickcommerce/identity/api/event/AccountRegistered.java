package com.binaydungdung.quickcommerce.identity.api.event;

import com.binaydungdung.quickcommerce.identity.api.AccountId;
import com.binaydungdung.quickcommerce.shareddomain.event.DomainEvent;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/** email is null for an account signed up with a mobile number alone. */
public record AccountRegistered(
        UUID eventId,
        Instant occurredAt,
        UUID correlationId,
        Optional<UUID> causationId,
        AccountId accountId,
        String email,
        String displayName
) implements DomainEvent {

    public static AccountRegistered of(AccountId accountId, String email, String displayName, Instant occurredAt) {
        return new AccountRegistered(
                UUID.randomUUID(), occurredAt, UUID.randomUUID(), Optional.empty(), accountId, email, displayName);
    }
}