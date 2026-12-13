package com.binaydungdung.quickcommerce.identity.password.services;

import com.binaydungdung.quickcommerce.identity.password.models.PasswordHash;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

@Component
public class BCryptPasswordHasher implements PasswordHasher {

    static final int MIN_STRENGTH = 10;
    static final int MAX_STRENGTH = 16;

    private final PasswordEncoder encoder;

    public BCryptPasswordHasher(@Value("${identity.password.bcrypt-strength:12}") int strength) {
        if (strength < MIN_STRENGTH || strength > MAX_STRENGTH) {
            throw new IllegalArgumentException(
                    "identity.password.bcrypt-strength must be between " + MIN_STRENGTH + " and " + MAX_STRENGTH);
        }
        this.encoder = new BCryptPasswordEncoder(strength);
    }

    @Override
    public PasswordHash hash(String rawPassword) {
        return new PasswordHash(encoder.encode(rawPassword));
    }

    @Override
    public boolean matches(String rawPassword, PasswordHash hash) {
        return encoder.matches(rawPassword, hash.encodedValue());
    }

    @Override
    public boolean needsRehash(PasswordHash hash) {
        return encoder.upgradeEncoding(hash.encodedValue());
    }
}