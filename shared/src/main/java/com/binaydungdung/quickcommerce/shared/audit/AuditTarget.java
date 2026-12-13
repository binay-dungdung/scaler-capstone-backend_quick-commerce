package com.binaydungdung.quickcommerce.shared.audit;

import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * What it was done to: a type in lower case words joined by hyphens, such as account, order or dead-letter, and the
 * thing's id. The id is text, because a few things are named by more than one id, such as a store's stock of one
 * product (store id, then product id, joined by a slash).
 */
public record AuditTarget(String type, String id) {

    public static final int MAX_TYPE_LENGTH = 30;
    public static final int MAX_ID_LENGTH = 100;
    private static final Pattern TYPE = Pattern.compile("[a-z]+(-[a-z]+)*");

    public AuditTarget {
        Objects.requireNonNull(type, "type must not be null");
        Objects.requireNonNull(id, "id must not be null");
    }

    public static AuditTarget of(String type, UUID id) {
        return of(type, Objects.requireNonNull(id, "id must not be null").toString());
    }

    public static AuditTarget of(String type, String id) {
        if (type == null || type.length() > MAX_TYPE_LENGTH || !TYPE.matcher(type).matches()) {
            throw new IllegalArgumentException("target type must be lower case words joined by hyphens, at most "
                    + MAX_TYPE_LENGTH + " characters: " + type);
        }
        if (id == null || id.isBlank() || id.length() > MAX_ID_LENGTH) {
            throw new IllegalArgumentException("target id must not be blank and at most " + MAX_ID_LENGTH
                    + " characters");
        }
        return new AuditTarget(type, id);
    }
}
