package com.binaydungdung.quickcommerce.identity.otp.services;

import com.binaydungdung.quickcommerce.identity.api.otp.CodeSent;
import com.binaydungdung.quickcommerce.identity.otp.configs.OtpProperties;
import com.binaydungdung.quickcommerce.identity.otp.models.OtpCode;
import com.binaydungdung.quickcommerce.identity.otp.models.OtpEndReason;
import com.binaydungdung.quickcommerce.identity.otp.repositories.OtpCodeRepository;
import com.binaydungdung.quickcommerce.shared.domain.phone.MobileNumber;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Makes and checks the codes of both OTP flows, so login and adding a number follow the same rules. Every method runs
 * in the caller's transaction. A wrong try is saved like a right one, so the caller must commit when it fails too.
 */
public class OtpCodes {

    private final OtpCodeRepository codes;
    private final OtpHasher hasher;
    private final Clock clock;
    private final Duration validFor;
    private final Duration askAgainAfter;
    private final int maxWrongTries;
    private final int maxPerHour;

    public OtpCodes(OtpCodeRepository codes, OtpHasher hasher, Clock clock, OtpProperties properties) {
        this.codes = codes;
        this.hasher = hasher;
        this.clock = clock;
        this.validFor = properties.validFor();
        this.askAgainAfter = properties.askAgainAfter();
        this.maxWrongTries = properties.maxWrongTries();
        this.maxPerHour = properties.maxPerHour();
    }

    /** The same answer for every request, whether a code was made or not. */
    public CodeSent codeSent() {
        return new CodeSent(validFor, askAgainAfter);
    }

    /**
     * Ends the number's earlier login code and makes a new one, returning the code to send. Empty when the last login
     * code to the number is younger than askAgainAfter, or the number has had maxPerHour login codes in the last hour;
     * the earlier code then keeps working. The caller must hold the number's advisory lock, so two requests cannot
     * both pass the checks.
     */
    public Optional<String> newLoginCode(MobileNumber number) {
        Instant now = clock.instant();
        if (tooSoon(codes.findLastLoginCodeCreatedAt(number.value()), now)
                || codes.countLoginCodesSince(number.value(), now.minus(Duration.ofHours(1))) >= maxPerHour) {
            return Optional.empty();
        }
        codes.endLiveLoginCode(number.value(), OtpEndReason.REPLACED.name(), now);
        UUID id = UUID.randomUUID();
        String code = OtpHasher.newCode();
        codes.save(OtpCode.forLogin(id, number, hasher.hash(id, code), now, now.plus(validFor)));
        return Optional.of(code);
    }

    /**
     * Like newLoginCode, for a code that adds the number to the account. The wait is per number, so someone who typed
     * a wrong number can fix it at once; the hourly cap is per account, to any number. The caller must hold the
     * account's row lock.
     */
    public Optional<String> newAddNumberCode(UUID accountId, MobileNumber number) {
        Instant now = clock.instant();
        if (tooSoon(codes.findLastAddNumberCodeCreatedAt(accountId, number.value()), now)
                || codes.countAddNumberCodesSince(accountId, now.minus(Duration.ofHours(1))) >= maxPerHour) {
            return Optional.empty();
        }
        codes.endLiveAddNumberCode(accountId, OtpEndReason.REPLACED.name(), now);
        UUID id = UUID.randomUUID();
        String code = OtpHasher.newCode();
        codes.save(OtpCode.forAddingNumber(id, accountId, number, hasher.hash(id, code), now, now.plus(validFor)));
        return Optional.of(code);
    }

    /**
     * True when the code is the number's live login code. The code stays live and its row stays locked until the
     * transaction ends, so the caller can still ask for a display name before signing up; it calls useLoginCode once
     * it logs in or signs up. A wrong code counts as a try, and the last allowed wrong try ends the code. An expired
     * code is refused without counting.
     */
    public boolean isRightLoginCode(MobileNumber number, String code) {
        return check(codes.lockLiveLoginCode(number.value()), number, code).isPresent();
    }

    /** Uses up the number's live login code, which isRightLoginCode has just checked in this transaction. */
    public void useLoginCode(MobileNumber number) {
        codes.endLiveLoginCode(number.value(), OtpEndReason.USED.name(), clock.instant());
    }

    /**
     * True when the code is the account's live code to add a number and was sent to this number; the code is then
     * used up. Wrong and expired codes count as for isRightLoginCode, and a code sent to another number is refused
     * without counting.
     */
    public boolean useAddNumberCode(UUID accountId, MobileNumber number, String code) {
        Optional<OtpCode> right = check(codes.lockLiveAddNumberCode(accountId), number, code);
        right.ifPresent(live -> {
            live.markUsed(clock.instant());
            codes.save(live);
        });
        return right.isPresent();
    }

    private boolean tooSoon(Optional<Instant> last, Instant now) {
        return last.isPresent() && now.isBefore(last.get().plus(askAgainAfter));
    }

    private Optional<OtpCode> check(Optional<OtpCode> found, MobileNumber number, String code) {
        Instant now = clock.instant();
        if (found.isEmpty() || !found.get().canBeUsed(now) || !found.get().isFor(number)) {
            return Optional.empty();
        }
        OtpCode live = found.get();
        if (hasher.matches(live.getId(), code, live.getCodeHash())) {
            return found;
        }
        live.countWrongTry(maxWrongTries, now);
        codes.save(live);
        return Optional.empty();
    }
}
