package com.binaydungdung.quickcommerce.identity.api.account;

import com.binaydungdung.quickcommerce.shared.domain.id.Identifier;

import java.util.Objects;
import java.util.UUID;

public record AccountId(UUID value) implements Identifier {

    public AccountId {
        Objects.requireNonNull(value, "AccountId value must not be null");
    }

    public static AccountId newId() {
        return new AccountId(UUID.randomUUID());
    }
}