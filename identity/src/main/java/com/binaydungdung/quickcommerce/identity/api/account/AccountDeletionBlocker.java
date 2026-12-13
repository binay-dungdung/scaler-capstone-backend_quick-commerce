package com.binaydungdung.quickcommerce.identity.api.account;

import java.util.Objects;

/** Why an account cannot be deleted yet. code is an API error code, such as ACCOUNT_HAS_OPEN_ORDERS. */
public record AccountDeletionBlocker(String code, String detail) {

    public AccountDeletionBlocker {
        Objects.requireNonNull(code, "code must not be null");
        Objects.requireNonNull(detail, "detail must not be null");
    }
}
