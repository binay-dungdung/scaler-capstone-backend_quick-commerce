package com.binaydungdung.quickcommerce.identity.domain;

import com.binaydungdung.quickcommerce.identity.api.AccountId;
import com.binaydungdung.quickcommerce.identity.api.Role;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccountTest {

    private static final PasswordHash HASH = new PasswordHash("hashed");
    private static final Instant NOW = Instant.parse("2026-11-17T10:00:00Z");

    @Test
    void newAccountIsAnActiveCustomerWithNormalisedEmail() {
        Account account = Account.register(AccountId.newId(), "  Binay@Example.COM ", HASH, "Binay", NOW);

        assertThat(account.email()).isEqualTo("binay@example.com");
        assertThat(account.roles()).containsExactly(Role.CUSTOMER);
        assertThat(account.status()).isEqualTo(AccountStatus.ACTIVE);
    }

    @Test
    void rolesCannotBeChangedFromOutside() {
        Account account = Account.register(AccountId.newId(), "binay@example.com", HASH, "Binay", NOW);

        Set<Role> roles = account.roles();
        roles.add(Role.PLATFORM_ADMIN);

        assertThat(account.roles()).containsExactly(Role.CUSTOMER);
    }

    @Test
    void blankEmailIsRejected() {
        assertThatThrownBy(() -> Account.register(AccountId.newId(), " ", HASH, "Binay", NOW))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("email must not be blank");
    }

    @Test
    void passwordHashIsMaskedInToString() {
        assertThat(HASH.toString()).doesNotContain("hashed");
    }
}