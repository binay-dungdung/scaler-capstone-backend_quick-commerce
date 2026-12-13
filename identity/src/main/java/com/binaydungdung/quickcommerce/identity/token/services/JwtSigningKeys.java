package com.binaydungdung.quickcommerce.identity.token.services;

import com.binaydungdung.quickcommerce.identity.token.models.JwtSigningKey;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.RSAKey;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Every signing key the server knows, ordered by the time each one starts signing. This is what makes key rotation
 * possible without logging anyone out:
 * <ul>
 *     <li>The newest key whose start time has passed signs new access tokens.</li>
 *     <li>A key whose start time is still ahead is already published and accepted, so services that cache the key
 *     set have it before the first token signed with it arrives.</li>
 *     <li>A key that a newer key has taken over from stays published and accepted for {@code keepAfterReplaced}, long
 *     enough for every token it signed to expire. After that it is dropped, even if it is still configured.</li>
 * </ul>
 */
public final class JwtSigningKeys {

    /** How long other services may cache the published key set. A new key must be published at least this early. */
    public static final Duration KEY_SET_CACHE_TIME = Duration.ofMinutes(15);

    private static final Logger log = LoggerFactory.getLogger(JwtSigningKeys.class);

    private final List<ScheduledKey> keys;
    private final Clock clock;
    private final AtomicReference<String> lastSigningKeyId = new AtomicReference<>();

    public JwtSigningKeys(List<JwtSigningKey> signingKeys, Duration keepAfterReplaced, Clock clock) {
        Objects.requireNonNull(keepAfterReplaced, "keepAfterReplaced must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        List<JwtSigningKey> sorted = sortedAndChecked(signingKeys);
        List<ScheduledKey> scheduled = new ArrayList<>();
        for (int i = 0; i < sorted.size(); i++) {
            Instant droppedAt = i + 1 < sorted.size() ? sorted.get(i + 1).activeFrom().plus(keepAfterReplaced) : null;
            scheduled.add(new ScheduledKey(sorted.get(i), publicJwk(sorted.get(i)), droppedAt));
        }
        this.keys = List.copyOf(scheduled);
        checkAndLogAtStartup(clock.instant());
    }

    /** The key that signs a token issued now. */
    public JwtSigningKey signingKey() {
        Instant now = clock.instant();
        JwtSigningKey current = keys.get(0).key();
        for (ScheduledKey scheduled : keys) {
            if (!scheduled.key().activeFrom().isAfter(now)) {
                current = scheduled.key();
            }
        }
        String previous = lastSigningKeyId.getAndSet(current.keyId());
        if (previous != null && !previous.equals(current.keyId())) {
            log.info("Access tokens are now signed with key {} instead of {}", current.keyId(), previous);
        }
        return current;
    }

    /** The public halves of the keys that are published and accepted right now. */
    public JWKSet publicKeySet() {
        Instant now = clock.instant();
        List<JWK> published = keys.stream()
                .filter(scheduled -> scheduled.isPublishedAt(now))
                .<JWK>map(ScheduledKey::publicJwk)
                .toList();
        return new JWKSet(published);
    }

    private static List<JwtSigningKey> sortedAndChecked(List<JwtSigningKey> signingKeys) {
        if (signingKeys == null || signingKeys.isEmpty()) {
            throw new IllegalArgumentException("At least one JWT signing key is needed");
        }
        Set<String> keyIds = new HashSet<>();
        Set<Instant> startTimes = new HashSet<>();
        for (JwtSigningKey key : signingKeys) {
            if (!keyIds.add(key.keyId())) {
                throw new IllegalArgumentException("JWT signing key id " + key.keyId() + " is used more than once");
            }
            if (!startTimes.add(key.activeFrom())) {
                throw new IllegalArgumentException("JWT signing keys must not share a start time, but "
                        + key.keyId() + " starts at " + key.activeFrom() + " like another key");
            }
        }
        return signingKeys.stream().sorted(Comparator.comparing(JwtSigningKey::activeFrom)).toList();
    }

    private void checkAndLogAtStartup(Instant now) {
        JwtSigningKey earliest = keys.get(0).key();
        if (earliest.activeFrom().isAfter(now)) {
            throw new IllegalArgumentException("No JWT signing key is active yet. The earliest, " + earliest.keyId()
                    + ", starts at " + earliest.activeFrom());
        }
        for (ScheduledKey scheduled : keys) {
            JwtSigningKey key = scheduled.key();
            if (!scheduled.isPublishedAt(now)) {
                log.info("JWT signing key {} was dropped at {} and can be removed from the configuration",
                        key.keyId(), scheduled.droppedAt());
            } else if (key.activeFrom().isAfter(now) && key.activeFrom().isBefore(now.plus(KEY_SET_CACHE_TIME))) {
                log.warn("JWT signing key {} starts signing at {}, less than {} from now. Services holding an older "
                        + "copy of the key set may reject its tokens until they fetch the set again",
                        key.keyId(), key.activeFrom(), KEY_SET_CACHE_TIME);
            }
        }
        log.info("Access tokens are signed with key {}", signingKey().keyId());
    }

    private static RSAKey publicJwk(JwtSigningKey key) {
        return new RSAKey.Builder(key.publicKey())
                .keyID(key.keyId())
                .keyUse(KeyUse.SIGNATURE)
                .algorithm(JWSAlgorithm.RS256)
                .build();
    }

    private record ScheduledKey(JwtSigningKey key, RSAKey publicJwk, Instant droppedAt) {

        boolean isPublishedAt(Instant now) {
            return droppedAt == null || now.isBefore(droppedAt);
        }
    }
}