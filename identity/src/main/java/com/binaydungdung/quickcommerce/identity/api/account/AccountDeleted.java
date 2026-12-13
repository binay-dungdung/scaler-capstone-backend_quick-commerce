package com.binaydungdung.quickcommerce.identity.api.account;

import com.binaydungdung.quickcommerce.shared.domain.events.DomainEvent;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * An account was deleted. For services outside this app that keep copies of account data, such as a CRM or an
 * analytics store, to remove theirs. deletedBy is the account itself or the platform admin who deleted it. Keyed by
 * account, on the same topic as AccountRegistered, so a consumer reads the two in order.
 */
public record AccountDeleted(
        UUID eventId,
        Instant occurredAt,
        UUID correlationId,
        Optional<UUID> causationId,
        UUID accountId,
        UUID deletedBy
) implements DomainEvent {

    public static final String TOPIC = "identity.account-events";

    public static AccountDeleted of(AccountId accountId, AccountId deletedBy, Instant occurredAt) {
        UUID eventId = UUID.randomUUID();
        return new AccountDeleted(eventId, occurredAt, eventId, Optional.empty(), accountId.value(),
                deletedBy.value());
    }

    @Override
    public String topic() {
        return TOPIC;
    }

    @Override
    public String key() {
        return accountId.toString();
    }
}
