package com.binaydungdung.quickcommerce.identity.token.services;

import com.binaydungdung.quickcommerce.identity.TestKeys;
import com.binaydungdung.quickcommerce.identity.token.models.JwtSigningKey;
import com.binaydungdung.quickcommerce.shared.testing.MovableClock;
import com.nimbusds.jose.jwk.JWK;
import com.nimbusds.jose.jwk.JWKSet;
import org.junit.jupiter.api.Test;

import java.security.KeyPair;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtSigningKeysTest {

    private static final Instant NOW = Instant.parse("2026-11-25T10:00:00Z");
    private static final Instant SWITCH_AT = NOW.plus(Duration.ofHours(1));
    private static final KeyPair NEXT_PAIR = TestKeys.generate(2048);

    private final MovableClock clock = new MovableClock(NOW);
    private final JwtSigningKey current = TestKeys.signingKey("2026-11-key-1", TestKeys.RSA_2048, null);
    private final JwtSigningKey next = TestKeys.signingKey("2026-11-key-2", NEXT_PAIR, SWITCH_AT);

    @Test
    void signingKeyWhenOneKeyShouldSignAndPublishIt() {
        JwtSigningKeys keys = TestKeys.onlyKey("2026-11-key-1", TestKeys.RSA_2048, clock);

        assertThat(keys.signingKey().keyId()).isEqualTo("2026-11-key-1");
        assertThat(publishedIds(keys)).containsExactly("2026-11-key-1");
    }

    @Test
    void publicKeysWhenNextKeyNotStartedShouldPublishIt() {
        JwtSigningKeys keys = rotating();

        assertThat(keys.signingKey().keyId()).isEqualTo("2026-11-key-1");
        assertThat(publishedIds(keys)).containsExactlyInAnyOrder("2026-11-key-1", "2026-11-key-2");
    }

    @Test
    void signingKeyWhenNextKeyStartedShouldUseIt() {
        JwtSigningKeys keys = rotating();

        clock.moveBy(Duration.ofHours(1).minusSeconds(1));
        assertThat(keys.signingKey().keyId()).isEqualTo("2026-11-key-1");
        clock.moveBy(Duration.ofSeconds(1));
        assertThat(keys.signingKey().keyId()).isEqualTo("2026-11-key-2");
    }

    @Test
    void publicKeysWhenKeyReplacedShouldPublishUntilLastTokenExpires() {
        JwtSigningKeys keys = rotating();

        clock.moveBy(Duration.ofHours(1).plus(TestKeys.KEEP_AFTER_REPLACED).minusSeconds(1));
        assertThat(publishedIds(keys)).containsExactlyInAnyOrder("2026-11-key-1", "2026-11-key-2");
        clock.moveBy(Duration.ofSeconds(1));
        assertThat(publishedIds(keys)).containsExactly("2026-11-key-2");
    }

    @Test
    void createWhenKeysAreInAnyOrderShouldWork() {
        JwtSigningKeys keys = new JwtSigningKeys(List.of(next, current), TestKeys.KEEP_AFTER_REPLACED, clock);

        assertThat(keys.signingKey().keyId()).isEqualTo("2026-11-key-1");
        clock.moveBy(Duration.ofHours(1));
        assertThat(keys.signingKey().keyId()).isEqualTo("2026-11-key-2");
    }

    @Test
    void publicKeysWhenKeyDroppedBeforeStartupShouldNotPublishIt() {
        clock.moveBy(Duration.ofDays(1));

        JwtSigningKeys keys = rotating();

        assertThat(keys.signingKey().keyId()).isEqualTo("2026-11-key-2");
        assertThat(publishedIds(keys)).containsExactly("2026-11-key-2");
    }

    @Test
    void createWhenNoKeyIsActiveNowShouldThrowException() {
        JwtSigningKey later = TestKeys.signingKey("2026-11-key-2", NEXT_PAIR, SWITCH_AT);

        assertThatThrownBy(() -> new JwtSigningKeys(List.of(later), TestKeys.KEEP_AFTER_REPLACED, clock))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("No JWT signing key is active yet. The earliest, 2026-11-key-2, starts at " + SWITCH_AT);
    }

    @Test
    void createWhenKeyIdsRepeatShouldThrowException() {
        JwtSigningKey sameId = TestKeys.signingKey("2026-11-key-1", NEXT_PAIR, SWITCH_AT);

        assertThatThrownBy(() -> new JwtSigningKeys(List.of(current, sameId), TestKeys.KEEP_AFTER_REPLACED, clock))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("JWT signing key id 2026-11-key-1 is used more than once");
    }

    @Test
    void createWhenTwoKeysStartTogetherShouldThrowException() {
        JwtSigningKey sameStart = TestKeys.signingKey("2026-11-key-2", NEXT_PAIR, null);

        assertThatThrownBy(() -> new JwtSigningKeys(List.of(current, sameStart), TestKeys.KEEP_AFTER_REPLACED, clock))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("must not share a start time");
    }

    @Test
    void keySetShouldHoldOnlyPublicKeys() throws Exception {
        JWKSet keySet = rotating().publicKeySet();

        assertThat(keySet.getKeys()).noneMatch(JWK::isPrivate);
        assertThat(keySet.getKeyByKeyId("2026-11-key-2").toRSAKey().toRSAPublicKey()).isEqualTo(NEXT_PAIR.getPublic());
    }

    private JwtSigningKeys rotating() {
        return new JwtSigningKeys(List.of(current, next), TestKeys.KEEP_AFTER_REPLACED, clock);
    }

    private static List<String> publishedIds(JwtSigningKeys keys) {
        return keys.publicKeySet().getKeys().stream().map(JWK::getKeyID).toList();
    }
}