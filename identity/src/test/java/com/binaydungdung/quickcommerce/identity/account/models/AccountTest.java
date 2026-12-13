package com.binaydungdung.quickcommerce.identity.account.models;

import com.binaydungdung.quickcommerce.identity.api.account.Role;
import com.binaydungdung.quickcommerce.identity.password.models.PasswordHash;
import com.binaydungdung.quickcommerce.shared.domain.phone.MobileNumber;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccountTest {

    private static final PasswordHash HASH = new PasswordHash("hashed");
    private static final Instant NOW = Instant.parse("2026-11-17T10:00:00Z");

    @Test
    void registerShouldCreateActiveCustomerWithNormalisedEmail() {
        Account account = Account.register("  Binay@Example.COM ", HASH, "Binay", NOW);

        assertThat(account.getEmail()).isEqualTo("binay@example.com");
        assertThat(account.getRoles()).containsExactly(Role.CUSTOMER);
        assertThat(account.getStatus()).isEqualTo(AccountStatus.ACTIVE);
    }

    @Test
    void getRolesShouldNotAllowChanges() {
        Account account = Account.register("binay@example.com", HASH, "Binay", NOW);

        Set<Role> roles = account.getRoles();
        roles.add(Role.PLATFORM_ADMIN);

        assertThat(account.getRoles()).containsExactly(Role.CUSTOMER);
    }

    @Test
    void grantRoleAndRevokeRoleShouldSayWhetherAnythingChanged() {
        Account account = Account.register("binay@example.com", HASH, "Binay", NOW);

        assertThat(account.grantRole(Role.STORE_OPERATOR)).isTrue();
        assertThat(account.grantRole(Role.STORE_OPERATOR)).isFalse();
        assertThat(account.hasRole(Role.STORE_OPERATOR)).isTrue();
        assertThat(account.getRoles()).containsExactlyInAnyOrder(Role.CUSTOMER, Role.STORE_OPERATOR);

        assertThat(account.revokeRole(Role.STORE_OPERATOR)).isTrue();
        assertThat(account.revokeRole(Role.STORE_OPERATOR)).isFalse();
        assertThat(account.hasRole(Role.STORE_OPERATOR)).isFalse();
        assertThat(account.getRoles()).containsExactly(Role.CUSTOMER);
    }

    @Test
    void registerWhenEmailIsBlankShouldThrowException() {
        assertThatThrownBy(() -> Account.register(" ", HASH, "Binay", NOW))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("email must not be blank");
    }

    @Test
    void registerWhenEmailIsTooLongShouldThrowException() {
        String email = "b".repeat(243) + "@example.com";

        assertThatThrownBy(() -> Account.register(email, HASH, "Binay", NOW))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("email must be at most 254 characters");
    }

    @Test
    void registerShouldTrimDisplayNameAndLimitTo100Characters() {
        Account account = Account.register("binay@example.com", HASH, "  Binay  ", NOW);

        assertThat(account.getDisplayName()).isEqualTo("Binay");
        assertThatThrownBy(() -> Account.register("binay@example.com", HASH, "b".repeat(101), NOW))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("displayName must be at most 100 characters");
    }

    @Test
    void signUpWithMobileNumberShouldHaveNoEmailOrPasswordAndKeepNumber() {
        MobileNumber number = new MobileNumber("+919876543210");

        Account account = Account.signUpWithMobileNumber(number, " Binay ", NOW);

        assertThat(account.getEmail()).isNull();
        assertThat(account.getPasswordHash()).isNull();
        assertThat(account.hasEmail()).isFalse();
        assertThat(account.getDisplayName()).isEqualTo("Binay");
        assertThat(account.hasMobileNumber(number)).isTrue();
        assertThat(account.getMobileNumberVerifiedAt()).isEqualTo(NOW);
        assertThat(account.getRoles()).containsExactly(Role.CUSTOMER);
        assertThatThrownBy(account::removeMobileNumber).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> account.changePassword(HASH)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void registerWhenEmailWithoutPasswordOrPasswordWithoutEmailShouldThrowException() {
        assertThatThrownBy(() -> Account.register("binay@example.com", null, "Binay", NOW))
                .hasMessage("email and passwordHash must both be set or both be null");
    }

    @Test
    void toStringShouldMaskPasswordHash() {
        assertThat(HASH.toString()).doesNotContain("hashed");
    }
}