package com.binaydungdung.quickcommerce.identity.domain;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

@Converter
class PasswordHashConverter implements AttributeConverter<PasswordHash, String> {

    @Override
    public String convertToDatabaseColumn(PasswordHash hash) {
        return hash == null ? null : hash.encodedValue();
    }

    @Override
    public PasswordHash convertToEntityAttribute(String encodedValue) {
        return encodedValue == null ? null : new PasswordHash(encodedValue);
    }
}