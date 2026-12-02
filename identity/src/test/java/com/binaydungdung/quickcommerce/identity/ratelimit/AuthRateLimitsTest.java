package com.binaydungdung.quickcommerce.identity.ratelimit;

import com.binaydungdung.quickcommerce.identity.ratelimit.RateLimiter.Decision;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuthRateLimitsTest {

    private static final Decision DENIED = Decision.denied(Duration.ofSeconds(30));

    private final RateLimiter limiter = mock(RateLimiter.class);
    private final RateLimitProperties limits = new RateLimitProperties(null, null, null, null, null, null, null, null, null, null);
    private final AuthRateLimits rateLimits = new AuthRateLimits(limiter, limits);

    @Test
    void loginChecksTheIpThenTheEmail() {
        when(limiter.tryAcquire(any(), any())).thenReturn(Decision.ALLOWED);

        assertThat(rateLimits.login("198.51.100.4", "binay@example.com")).isEqualTo(Decision.ALLOWED);

        verify(limiter).tryAcquire("login:ip:198.51.100.4", limits.loginPerIp());
        verify(limiter).tryAcquire("login:email:" + AuthRateLimits.emailKey("binay@example.com"),
                limits.loginPerEmail());
    }

    @Test
    void aBlockedIpDoesNotCountAgainstTheEmail() {
        when(limiter.tryAcquire(startsWith("login:ip:"), any())).thenReturn(DENIED);

        assertThat(rateLimits.login("198.51.100.4", "binay@example.com")).isEqualTo(DENIED);

        verify(limiter, never()).tryAcquire(startsWith("login:email:"), any());
    }

    @Test
    void aBlockedEmailBlocksTheLoginFromAnyIp() {
        when(limiter.tryAcquire(startsWith("login:ip:"), any())).thenReturn(Decision.ALLOWED);
        when(limiter.tryAcquire(startsWith("login:email:"), any())).thenReturn(DENIED);

        assertThat(rateLimits.login("203.0.113.9", "binay@example.com")).isEqualTo(DENIED);
    }

    @Test
    void registerUsesItsOwnLimits() {
        when(limiter.tryAcquire(any(), any())).thenReturn(Decision.ALLOWED);

        rateLimits.register("198.51.100.4", "binay@example.com");

        verify(limiter).tryAcquire("register:ip:198.51.100.4", limits.registerPerIp());
        verify(limiter).tryAcquire("register:email:" + AuthRateLimits.emailKey("binay@example.com"),
                limits.registerPerEmail());
    }

    @Test
    void confirmingARegistrationIsLimitedByIpOnly() {
        when(limiter.tryAcquire(any(), any())).thenReturn(Decision.ALLOWED);

        rateLimits.confirmRegistration("198.51.100.4");

        verify(limiter).tryAcquire("register-confirm:ip:198.51.100.4", limits.confirmRegistrationPerIp());
    }

    @Test
    void aPasswordResetChecksTheIpThenTheEmailWithItsOwnLimits() {
        when(limiter.tryAcquire(any(), any())).thenReturn(Decision.ALLOWED);

        rateLimits.passwordReset("198.51.100.4", "binay@example.com");

        verify(limiter).tryAcquire("password-reset:ip:198.51.100.4", limits.passwordResetPerIp());
        verify(limiter).tryAcquire("password-reset:email:" + AuthRateLimits.emailKey("binay@example.com"),
                limits.passwordResetPerEmail());
    }

    @Test
    void aBlockedIpDoesNotCountAPasswordResetAgainstTheEmail() {
        when(limiter.tryAcquire(startsWith("password-reset:ip:"), any())).thenReturn(DENIED);

        assertThat(rateLimits.passwordReset("198.51.100.4", "binay@example.com")).isEqualTo(DENIED);

        verify(limiter, never()).tryAcquire(startsWith("password-reset:email:"), any());
    }

    @Test
    void settingANewPasswordWithALinkIsLimitedByIpOnly() {
        when(limiter.tryAcquire(any(), any())).thenReturn(Decision.ALLOWED);

        rateLimits.confirmPasswordReset("198.51.100.4");

        verify(limiter).tryAcquire("password-reset-confirm:ip:198.51.100.4", limits.confirmPasswordResetPerIp());
    }

    @Test
    void refreshIsLimitedByIpOnly() {
        when(limiter.tryAcquire(any(), any())).thenReturn(Decision.ALLOWED);

        rateLimits.refresh("198.51.100.4");

        verify(limiter).tryAcquire("refresh:ip:198.51.100.4", limits.refreshPerIp());
    }

    @Test
    void theEmailKeyIsAHashOfTheNormalisedEmail() {
        String key = AuthRateLimits.emailKey("binay@example.com");

        assertThat(AuthRateLimits.emailKey("  Binay@Example.COM ")).isEqualTo(key);
        assertThat(key).hasSize(64).doesNotContain("binay");
    }

    @Test
    void ipv4AddressesAreUsedAsTheyAre() {
        assertThat(AuthRateLimits.addressKey("198.51.100.4")).isEqualTo("198.51.100.4");
    }

    @Test
    void ipv6AddressesInOneSlash64ShareALimit() {
        assertThat(AuthRateLimits.addressKey("2001:db8:1:2:aaaa::1"))
                .isEqualTo(AuthRateLimits.addressKey("2001:db8:1:2:bbbb:cccc:dddd:eeee"))
                .isEqualTo("2001:db8:1:2:0:0:0:0/64");
        assertThat(AuthRateLimits.addressKey("2001:db8:1:3::1")).isEqualTo("2001:db8:1:3:0:0:0:0/64");
    }

    @Test
    void anIpv4MappedAddressCountsAsTheIpv4Address() {
        assertThat(AuthRateLimits.addressKey("::ffff:198.51.100.4")).isEqualTo("198.51.100.4");
    }

    @Test
    void aMissingOrUnparsableAddressIsUsedWithoutALookup() {
        assertThat(AuthRateLimits.addressKey(null)).isEqualTo("unknown");
        assertThat(AuthRateLimits.addressKey(" ")).isEqualTo("unknown");
        assertThat(AuthRateLimits.addressKey("not:an:address")).isEqualTo("not:an:address");
        assertThat(AuthRateLimits.addressKey("example.com")).isEqualTo("example.com");
    }
}