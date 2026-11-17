package com.binaydungdung.quickcommerce.identity.domain;

import java.util.Objects;

public record PasswordHash(String encodedValue) {

    public PasswordHash {
        Objects.requireNonNull(encodedValue, "encodedValue must not be null");
        if (encodedValue.isBlank()) {
            throw new IllegalArgumentException("encodedValue must not be blank");
        }
    }

    @Override
    public String toString() {
        return "PasswordHash[****]";
    }
}