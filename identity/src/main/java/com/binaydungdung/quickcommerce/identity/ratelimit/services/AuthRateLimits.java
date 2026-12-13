package com.binaydungdung.quickcommerce.identity.ratelimit.services;

import com.binaydungdung.quickcommerce.identity.account.models.Account;
import com.binaydungdung.quickcommerce.identity.ratelimit.configs.RateLimitProperties;
import com.binaydungdung.quickcommerce.shared.domain.phone.MobileNumber;
import com.binaydungdung.quickcommerce.shared.ratelimit.RateLimiter;
import com.binaydungdung.quickcommerce.shared.ratelimit.RateLimiter.Decision;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Decides whether a request to an open auth endpoint may go ahead. Every attempt counts,
 * successful or not. The IP limit is checked first, so a blocked machine does not count against the email.
 *
 * <p>Emails and mobile numbers are stored in Redis only as a SHA-256 hash, so key names never hold an address or a
 * number.
 * IPv6 callers are grouped by their /64 network, because one home or phone usually gets a whole /64 and could
 * otherwise use a fresh address for every request.
 */
public class AuthRateLimits {

    private static final Pattern IPV6_LITERAL = Pattern.compile("[0-9a-fA-F:][0-9a-fA-F:.]*");

    private final RateLimiter limiter;
    private final RateLimitProperties limits;

    public AuthRateLimits(RateLimiter limiter, RateLimitProperties limits) {
        this.limiter = Objects.requireNonNull(limiter, "limiter must not be null");
        this.limits = Objects.requireNonNull(limits, "limits must not be null");
    }

    public Decision register(String ipAddress, String email) {
        Decision byIp = limiter.tryAcquire("register:ip:" + addressKey(ipAddress), limits.registerPerIp());
        return byIp.allowed()
                ? limiter.tryAcquire("register:email:" + emailKey(email), limits.registerPerEmail())
                : byIp;
    }

    public Decision login(String ipAddress, String email) {
        Decision byIp = limiter.tryAcquire("login:ip:" + addressKey(ipAddress), limits.loginPerIp());
        return byIp.allowed()
                ? limiter.tryAcquire("login:email:" + emailKey(email), limits.loginPerEmail())
                : byIp;
    }

    public Decision confirmRegistration(String ipAddress) {
        return limiter.tryAcquire("register-confirm:ip:" + addressKey(ipAddress), limits.confirmRegistrationPerIp());
    }

    public Decision passwordReset(String ipAddress, String email) {
        Decision byIp = limiter.tryAcquire("password-reset:ip:" + addressKey(ipAddress), limits.passwordResetPerIp());
        return byIp.allowed()
                ? limiter.tryAcquire("password-reset:email:" + emailKey(email), limits.passwordResetPerEmail())
                : byIp;
    }

    public Decision confirmPasswordReset(String ipAddress) {
        return limiter.tryAcquire("password-reset-confirm:ip:" + addressKey(ipAddress),
                limits.confirmPasswordResetPerIp());
    }

    public Decision sendCode(String ipAddress, MobileNumber number) {
        Decision byIp = limiter.tryAcquire("otp-send:ip:" + addressKey(ipAddress), limits.sendCodePerIp());
        return byIp.allowed()
                ? limiter.tryAcquire("otp-send:number:" + numberKey(number), limits.sendCodePerNumber())
                : byIp;
    }

    public Decision checkCode(String ipAddress, MobileNumber number) {
        Decision byIp = limiter.tryAcquire("otp-check:ip:" + addressKey(ipAddress), limits.checkCodePerIp());
        return byIp.allowed()
                ? limiter.tryAcquire("otp-check:number:" + numberKey(number), limits.checkCodePerNumber())
                : byIp;
    }

    public Decision refresh(String ipAddress) {
        return limiter.tryAcquire("refresh:ip:" + addressKey(ipAddress), limits.refreshPerIp());
    }

    static String emailKey(String email) {
        return sha256(Account.normaliseEmail(email));
    }

    static String numberKey(MobileNumber number) {
        return sha256(number.value());
    }

    private static String sha256(String value) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    /**
     * IPv4 addresses are used as they are. IPv6 addresses become their /64 network, and IPv4-mapped IPv6 addresses
     * become the IPv4 address. Only strings made of hex digits, colons and dots are parsed, so this never does a DNS
     * lookup. Anything else is used as it is.
     */
    static String addressKey(String ipAddress) {
        if (ipAddress == null || ipAddress.isBlank()) {
            return "unknown";
        }
        if (ipAddress.indexOf(':') < 0 || !IPV6_LITERAL.matcher(ipAddress).matches()) {
            return ipAddress;
        }
        try {
            byte[] bytes = InetAddress.getByName(ipAddress).getAddress();
            if (bytes.length == 4) {
                return InetAddress.getByAddress(bytes).getHostAddress();
            }
            Arrays.fill(bytes, 8, 16, (byte) 0);
            return InetAddress.getByAddress(bytes).getHostAddress() + "/64";
        } catch (UnknownHostException e) {
            return ipAddress;
        }
    }
}