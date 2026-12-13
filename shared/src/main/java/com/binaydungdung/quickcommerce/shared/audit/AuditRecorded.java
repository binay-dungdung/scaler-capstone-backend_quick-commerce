package com.binaydungdung.quickcommerce.shared.audit;

import com.binaydungdung.quickcommerce.shared.domain.events.DomainEvent;

import java.time.Instant;
import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * One action worth keeping a record of: who did what to which thing, when, and from where. A module publishes it in
 * the transaction of the change, like any other event, so a record exists if and only if the change was saved; the
 * audit module reads the topic and keeps the records. action is the thing's type and a past-tense verb, such as
 * account.role-granted or order.status-changed. details holds a few plain values that say more, such as the role or
 * the new status, and never a name, email, phone number or address, so the log holds no personal data beyond the
 * account ids and the request's IP address and user agent. Keyed by target, so the records about one thing are read
 * in the order they happened.
 */
public record AuditRecorded(
        UUID eventId,
        Instant occurredAt,
        UUID correlationId,
        Optional<UUID> causationId,
        String action,
        AuditActor actor,
        AuditTarget target,
        Map<String, String> details,
        String ipAddress,
        String userAgent
) implements DomainEvent {

    public static final String TOPIC = "audit.records";
    public static final int MAX_ACTION_LENGTH = 60;
    public static final int MAX_DETAILS = 20;
    public static final int MAX_DETAIL_KEY_LENGTH = 40;
    public static final int MAX_DETAIL_VALUE_LENGTH = 200;
    private static final Pattern ACTION = Pattern.compile("[a-z]+(-[a-z]+)*\\.[a-z]+(-[a-z]+)*");
    private static final Pattern DETAIL_KEY = Pattern.compile("[a-z][A-Za-z0-9]*");

    public AuditRecorded {
        Objects.requireNonNull(eventId, "eventId must not be null");
        Objects.requireNonNull(occurredAt, "occurredAt must not be null");
        Objects.requireNonNull(action, "action must not be null");
        Objects.requireNonNull(actor, "actor must not be null");
        Objects.requireNonNull(target, "target must not be null");
        details = details == null ? Map.of() : Collections.unmodifiableMap(new TreeMap<>(details));
    }

    /**
     * Done by whoever made the current request: its signed-in account, or the app itself outside a request or when
     * nobody is signed in.
     */
    public static AuditRecorded of(String action, AuditTarget target, Map<String, String> details, Instant now) {
        RequestOrigin origin = RequestOrigin.current();
        return create(action, origin.actor(), target, details, origin, now);
    }

    /**
     * Done by the account, named because the request has no signed-in account yet, as when logging in. The IP address
     * and user agent still come from the current request.
     */
    public static AuditRecorded byAccount(UUID accountId, String action, AuditTarget target,
                                          Map<String, String> details, Instant now) {
        return create(action, AuditActor.account(accountId), target, details, RequestOrigin.current(), now);
    }

    @Override
    public String topic() {
        return TOPIC;
    }

    @Override
    public String key() {
        return target.type() + ":" + target.id();
    }

    private static AuditRecorded create(String action, AuditActor actor, AuditTarget target,
                                        Map<String, String> details, RequestOrigin origin, Instant now) {
        if (action == null || action.length() > MAX_ACTION_LENGTH || !ACTION.matcher(action).matches()) {
            throw new IllegalArgumentException("action must be a type and a verb, such as account.role-granted: "
                    + action);
        }
        UUID eventId = UUID.randomUUID();
        return new AuditRecorded(eventId, now, eventId, Optional.empty(), action, actor, target, checked(details),
                origin.ipAddress(), origin.userAgent());
    }

    /** Leaves out details whose value is null, so a caller can pass an optional value as it is. */
    private static Map<String, String> checked(Map<String, String> details) {
        Map<String, String> kept = new TreeMap<>();
        if (details == null) {
            return kept;
        }
        details.forEach((key, value) -> {
            if (value != null) {
                kept.put(key, value);
            }
        });
        if (kept.size() > MAX_DETAILS) {
            throw new IllegalArgumentException("at most " + MAX_DETAILS + " details");
        }
        kept.forEach((key, value) -> {
            if (key.length() > MAX_DETAIL_KEY_LENGTH || !DETAIL_KEY.matcher(key).matches()) {
                throw new IllegalArgumentException("a detail key must be camelCase, at most "
                        + MAX_DETAIL_KEY_LENGTH + " characters: " + key);
            }
            if (value.length() > MAX_DETAIL_VALUE_LENGTH) {
                throw new IllegalArgumentException("the detail " + key + " is longer than "
                        + MAX_DETAIL_VALUE_LENGTH + " characters");
            }
        });
        return kept;
    }
}
