package com.binaydungdung.quickcommerce.identity.otp.services;

import com.binaydungdung.quickcommerce.identity.account.repositories.AccountRepository;
import com.binaydungdung.quickcommerce.identity.api.login.AuthenticationFailure;
import com.binaydungdung.quickcommerce.identity.api.otp.CodeSent;
import com.binaydungdung.quickcommerce.identity.api.otp.OtpLogin;
import com.binaydungdung.quickcommerce.identity.api.otp.OtpLoginCommand;
import com.binaydungdung.quickcommerce.identity.api.otp.OtpLoginService;
import com.binaydungdung.quickcommerce.identity.login.services.DefaultAuthenticationService;
import com.binaydungdung.quickcommerce.identity.otp.configs.OtpProperties;
import com.binaydungdung.quickcommerce.identity.registration.services.DefaultRegistrationService;
import com.binaydungdung.quickcommerce.notification.api.SmsMessage;
import com.binaydungdung.quickcommerce.notification.api.SmsService;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import com.binaydungdung.quickcommerce.shared.domain.phone.MobileNumber;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

/**
 * A login code belongs to the number, not to an account, so asking for one does not look up the number at all: the
 * answer and its timing are the same whether or not the number has an account, and the SMS goes out after the request
 * has answered. Whoever types in the right code has the phone, so they log in to the account that holds the number
 * then, or sign up if none does. A locked account hears that it is locked only after the right code, like a right
 * password on a locked account.
 *
 * <p>Both steps take the number's advisory lock first, then the account row, then the code row, the same order as
 * verifying a number, so a sign up and another account verifying the same number cannot both get it, and nothing
 * deadlocks. Each wrong try is saved, and the code stops working after the last allowed one, so a code cannot be
 * guessed even when the rate limiter is down.
 */
@Service
@Transactional
public class DefaultOtpLoginService implements OtpLoginService {

    private final AccountRepository accounts;
    private final OtpCodes otpCodes;
    private final SmsService sms;
    private final DefaultAuthenticationService authenticationService;
    private final OtpProperties properties;

    public DefaultOtpLoginService(AccountRepository accounts, OtpCodes otpCodes, SmsService sms,
                                  DefaultAuthenticationService authenticationService, OtpProperties properties) {
        this.accounts = accounts;
        this.otpCodes = otpCodes;
        this.sms = sms;
        this.authenticationService = authenticationService;
        this.properties = properties;
    }

    @Override
    public Result<CodeSent, AuthenticationFailure> sendLoginCode(MobileNumber mobileNumber) {
        if (!properties.allows(mobileNumber)) {
            return Result.failure(new AuthenticationFailure.CountryNotSupported(properties.countryCodes()));
        }
        accounts.lockMobileNumber(mobileNumber.value());
        Duration validFor = properties.validFor();
        otpCodes.newLoginCode(mobileNumber)
                .ifPresent(code -> sms.sendAfterCommit(new SmsMessage(mobileNumber, """
                        %s is your Quick Commerce login code. It expires in %s. Never share it: Quick Commerce \
                        will never ask you for it.""".formatted(code, DefaultRegistrationService.describe(validFor)))));
        return Result.success(otpCodes.codeSent());
    }

    @Override
    public Result<OtpLogin, AuthenticationFailure> loginWithCode(OtpLoginCommand command) {
        MobileNumber number = command.mobileNumber();
        accounts.lockMobileNumber(number.value());
        Optional<UUID> holderId = accounts.findIdByMobileNumber(number.value());
        holderId.ifPresent(accounts::lockById);
        if (!otpCodes.isRightLoginCode(number, command.code())) {
            return Result.failure(new AuthenticationFailure.InvalidOrExpiredCode());
        }
        if (holderId.isPresent()) {
            otpCodes.useLoginCode(number);
            return authenticationService.loginWithCheckedCode(holderId.get(), command.client())
                    .<Result<OtpLogin, AuthenticationFailure>>fold(
                            tokens -> Result.success(new OtpLogin(tokens, false)), Result::failure);
        }
        if (command.displayName() == null || command.displayName().isBlank()) {
            return Result.failure(new AuthenticationFailure.DisplayNameRequired());
        }
        otpCodes.useLoginCode(number);
        return Result.success(new OtpLogin(
                authenticationService.signUpWithCheckedCode(number, command.displayName(), command.client()), true));
    }
}
