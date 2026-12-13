package com.binaydungdung.quickcommerce.identity.mobilenumber.services;

import com.binaydungdung.quickcommerce.identity.account.models.Account;
import com.binaydungdung.quickcommerce.identity.account.repositories.AccountRepository;
import com.binaydungdung.quickcommerce.identity.account.services.DefaultAccountService;
import com.binaydungdung.quickcommerce.identity.api.account.AccountDetails;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.identity.api.login.AuthenticationFailure;
import com.binaydungdung.quickcommerce.identity.api.mobilenumber.MobileNumberService;
import com.binaydungdung.quickcommerce.identity.api.mobilenumber.VerifyMobileNumberCommand;
import com.binaydungdung.quickcommerce.identity.api.otp.CodeSent;
import com.binaydungdung.quickcommerce.identity.otp.configs.OtpProperties;
import com.binaydungdung.quickcommerce.identity.otp.services.OtpCodes;
import com.binaydungdung.quickcommerce.identity.registration.services.DefaultRegistrationService;
import com.binaydungdung.quickcommerce.notification.api.EmailMessage;
import com.binaydungdung.quickcommerce.notification.api.EmailOutbox;
import com.binaydungdung.quickcommerce.shared.audit.AuditRecorded;
import com.binaydungdung.quickcommerce.shared.audit.AuditTarget;
import com.binaydungdung.quickcommerce.shared.domain.events.DomainEventPublisher;
import com.binaydungdung.quickcommerce.notification.api.SmsMessage;
import com.binaydungdung.quickcommerce.notification.api.SmsService;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import com.binaydungdung.quickcommerce.shared.domain.phone.MobileNumber;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Every change locks in the same order as login: the number's advisory lock when a number is verified, then the account
 * rows in order of id, then the code rows. So two accounts verifying the same number, or each other's numbers, or a
 * sign up with the number, never deadlock and never both get it. A login code belongs to the number, so it needs no
 * change when the number moves: it logs in to whichever account holds the number when it is used. Every change is
 * emailed to the account it happened to, in the same transaction, when the account has an email, and written to the
 * audit log.
 */
@Service
@Transactional
public class DefaultMobileNumberService implements MobileNumberService {

    private final AccountRepository accounts;
    private final OtpCodes otpCodes;
    private final SmsService sms;
    private final EmailOutbox emailOutbox;
    private final DomainEventPublisher events;
    private final Clock clock;
    private final OtpProperties properties;

    public DefaultMobileNumberService(AccountRepository accounts, OtpCodes otpCodes, SmsService sms,
                                      EmailOutbox emailOutbox, DomainEventPublisher events, Clock clock,
                                      OtpProperties properties) {
        this.accounts = accounts;
        this.otpCodes = otpCodes;
        this.sms = sms;
        this.emailOutbox = emailOutbox;
        this.events = events;
        this.clock = clock;
        this.properties = properties;
    }

    @Override
    public Result<CodeSent, AuthenticationFailure> sendVerificationCode(AccountId accountId,
                                                                        MobileNumber mobileNumber) {
        if (!properties.allows(mobileNumber)) {
            return Result.failure(new AuthenticationFailure.CountryNotSupported(properties.countryCodes()));
        }
        if (accounts.lockById(accountId.value()).isEmpty()) {
            return Result.success(otpCodes.codeSent());
        }
        Duration validFor = properties.validFor();
        otpCodes.newAddNumberCode(accountId.value(), mobileNumber)
                .ifPresent(code -> sms.sendAfterCommit(new SmsMessage(mobileNumber, """
                        %s is your Quick Commerce code to add this number to your account. It expires in %s. \
                        Never share it: Quick Commerce will never ask you for it."""
                        .formatted(code, DefaultRegistrationService.describe(validFor)))));
        return Result.success(otpCodes.codeSent());
    }

    @Override
    public Result<AccountDetails, AuthenticationFailure> verifyMobileNumber(VerifyMobileNumberCommand command) {
        UUID accountId = command.accountId().value();
        MobileNumber number = command.mobileNumber();
        accounts.lockMobileNumber(number.value());
        Optional<UUID> holderId = accounts.findIdByMobileNumber(number.value()).filter(id -> !id.equals(accountId));
        Stream.concat(Stream.of(accountId), holderId.stream()).sorted().forEach(accounts::lockById);
        if (!otpCodes.useAddNumberCode(accountId, number, command.code())) {
            return Result.failure(new AuthenticationFailure.InvalidOrExpiredCode());
        }
        Optional<Account> found = accounts.findById(accountId);
        if (found.isEmpty()) {
            return Result.failure(new AuthenticationFailure.InvalidOrExpiredCode());
        }
        Optional<Account> holder = holderId.flatMap(accounts::findById).filter(h -> h.hasMobileNumber(number));
        if (holder.isPresent() && !holder.get().hasEmail()) {
            return Result.failure(new AuthenticationFailure.MobileNumberHasOwnAccount());
        }
        holder.ifPresent(h -> takeNumberAway(h, number));

        Account account = found.get();
        boolean changed = !account.hasMobileNumber(number);
        account.setVerifiedMobileNumber(number, clock.instant());
        accounts.saveAndFlush(account);
        if (changed && account.hasEmail()) {
            emailOutbox.add(numberAddedEmail(account.getEmail(), number));
        }
        if (changed) {
            audit(accountId, "account.mobile-number-verified", holder
                    .map(h -> Map.of("takenFromAccount", h.getId().toString()))
                    .orElse(Map.of()));
            holder.ifPresent(h -> audit(h.getId(), "account.mobile-number-removed",
                    Map.of("movedToAccount", accountId.toString())));
        }
        return Result.success(DefaultAccountService.details(account));
    }

    @Override
    public Result<Boolean, AuthenticationFailure> removeMobileNumber(AccountId accountId) {
        if (accounts.lockById(accountId.value()).isEmpty()) {
            return Result.success(false);
        }
        Optional<Account> account = accounts.findById(accountId.value());
        if (account.isEmpty() || account.get().getMobileNumber() == null) {
            return Result.success(false);
        }
        if (!account.get().hasEmail()) {
            return Result.failure(new AuthenticationFailure.MobileNumberNeededToLogIn());
        }
        MobileNumber removed = new MobileNumber(account.get().getMobileNumber());
        account.get().removeMobileNumber();
        accounts.save(account.get());
        emailOutbox.add(numberRemovedEmail(account.get().getEmail(), removed));
        audit(accountId.value(), "account.mobile-number-removed", Map.of());
        return Result.success(true);
    }

    /** Done by whoever made the request: the account itself. */
    private void audit(UUID accountId, String action, Map<String, String> details) {
        events.publish(AuditRecorded.of(action, AuditTarget.of("account", accountId), details, clock.instant()));
    }

    /**
     * The number is saved off the holder before it is saved on the new account, so the unique constraint holds. The
     * holder has an email, so it can still log in.
     */
    private void takeNumberAway(Account holder, MobileNumber number) {
        holder.removeMobileNumber();
        accounts.saveAndFlush(holder);
        emailOutbox.add(numberMovedEmail(holder.getEmail(), number));
    }

    private static EmailMessage numberAddedEmail(String email, MobileNumber number) {
        return new EmailMessage(email, "A mobile number was added to your Quick Commerce account", """
                The mobile number %s was just verified and added to your Quick Commerce account. You can now log \
                in with a code sent to it.

                If this was not you, log in, remove the number, change your password and contact support.
                """.formatted(number.masked()));
    }

    private static EmailMessage numberRemovedEmail(String email, MobileNumber number) {
        return new EmailMessage(email, "The mobile number was removed from your Quick Commerce account", """
                The mobile number %s was removed from your Quick Commerce account, so it can no longer be used to \
                log in. You can still log in with your email and password.

                If this was not you, change your password at once and contact support.
                """.formatted(number.masked()));
    }

    private static EmailMessage numberMovedEmail(String email, MobileNumber number) {
        return new EmailMessage(email, "The mobile number was removed from your Quick Commerce account", """
                The mobile number %s was verified by another Quick Commerce account, by typing in a code sent to \
                it, so it was removed from your account. This happens when a phone operator gives a number that \
                is no longer used to someone new. You can still log in with your email and password, and add your \
                current number again.
                """.formatted(number.masked()));
    }
}
