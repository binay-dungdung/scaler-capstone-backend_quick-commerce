package com.binaydungdung.quickcommerce.identity.api.passwordreset;

import com.binaydungdung.quickcommerce.identity.api.login.AuthenticationFailure;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;

/**
 * Sets a new password for someone who forgot theirs, in two steps. The first step takes an email and, if it has an
 * account, emails a one-time link. It answers the same whether or not the email has an account. The second step uses
 * the token from that link to set the new password and logs every device out.
 */
public interface PasswordResetService {

    void requestPasswordReset(RequestPasswordResetCommand command);

    /** Fails with WeakPassword, InvalidOrExpiredPasswordResetLink or AccountLocked. */
    Result<Void, AuthenticationFailure> resetPassword(ResetPasswordCommand command);
}