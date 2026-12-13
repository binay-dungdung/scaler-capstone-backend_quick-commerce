package com.binaydungdung.quickcommerce.shared.domain.phone;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * A mobile number in E.164 form: a plus sign, the country code and the number, with no spaces, such as +919876543210.
 * The app's number field adds the country code, so the server never has to guess it.
 */
public record MobileNumber(String value) {

    public static final String E164_PATTERN = "^\\+[1-9][0-9]{7,14}$";

    private static final Pattern E164 = Pattern.compile(E164_PATTERN);

    public MobileNumber {
        Objects.requireNonNull(value, "value must not be null");
        if (!E164.matcher(value).matches()) {
            throw new IllegalArgumentException("mobile number must be in E.164 form, such as +919876543210");
        }
    }

    /** Only the last four digits, for logs and messages, such as ******3210. */
    public String masked() {
        return "*".repeat(value.length() - 4) + value.substring(value.length() - 4);
    }

    @Override
    public String toString() {
        return masked();
    }
}
