package com.binaydungdung.quickcommerce.identity.otp.models;

/**
 * What a code proves once it is typed in. A code for one purpose never works for the other. A LOGIN code belongs to the
 * number and logs in to whichever account holds it, or signs up; an ADD_MOBILE_NUMBER code belongs to the account that
 * asked for it.
 */
public enum OtpPurpose {
    LOGIN,
    ADD_MOBILE_NUMBER;

    public boolean belongsToAccount() {
        return this == ADD_MOBILE_NUMBER;
    }
}
