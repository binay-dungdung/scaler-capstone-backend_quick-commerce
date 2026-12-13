package com.binaydungdung.quickcommerce.identity.account.controllers;

import com.binaydungdung.quickcommerce.identity.api.account.AccountDeletionFailure;
import com.binaydungdung.quickcommerce.shared.web.Problems;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/** The error answers of deleting an account, the same from both endpoints. */
final class AccountDeletionProblems {

    private AccountDeletionProblems() {
    }

    static ResponseEntity<?> of(AccountDeletionFailure failure) {
        if (failure instanceof AccountDeletionFailure.RecentLoginRequired recent) {
            return Problems.of(HttpStatus.FORBIDDEN, "RECENT_LOGIN_REQUIRED", "Log in again, then delete the account "
                    + "within " + recent.loginWithin().toMinutes() + " minutes");
        }
        if (failure instanceof AccountDeletionFailure.PlatformAdmin) {
            return Problems.of(HttpStatus.CONFLICT, "CANNOT_DELETE_PLATFORM_ADMIN", "A platform admin's account "
                    + "cannot be deleted; another platform admin must take PLATFORM_ADMIN away first");
        }
        if (failure instanceof AccountDeletionFailure.Blocked blocked) {
            return Problems.of(HttpStatus.CONFLICT, blocked.blocker().code(), blocked.blocker().detail());
        }
        return Problems.of(HttpStatus.NOT_FOUND, "ACCOUNT_NOT_FOUND", "There is no account with this id");
    }
}
