package com.binaydungdung.quickcommerce.identity.security;

import com.binaydungdung.quickcommerce.identity.domain.PasswordHash;

public interface PasswordHasher {

    PasswordHash hash(String rawPassword);

    boolean matches(String rawPassword, PasswordHash hash);

    boolean needsRehash(PasswordHash hash);
}