package com.binaydungdung.quickcommerce.catalog.models;

/** Checks on the text fields of categories and products. Text is stored without surrounding spaces. */
final class Text {

    private Text() {
    }

    static String require(String value, String field, int maxLength) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return limit(value.strip(), field, maxLength);
    }

    /** Null or blank text becomes null. */
    static String optional(String value, String field, int maxLength) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return limit(value.strip(), field, maxLength);
    }

    private static String limit(String value, String field, int maxLength) {
        if (value.length() > maxLength) {
            throw new IllegalArgumentException(field + " must be at most " + maxLength + " characters");
        }
        return value;
    }
}