package com.binaydungdung.quickcommerce.identity.password.services;

import com.binaydungdung.quickcommerce.identity.password.models.PasswordHash;

public interface PasswordHasher {

    PasswordHash hash(String rawPassword);

    boolean matches(String rawPassword, PasswordHash hash);

    boolean needsRehash(PasswordHash hash);
}