package com.binaydungdung.quickcommerce.identity.domain;

/** Why a code stopped working before it expired. */
public enum OtpEndReason {
    USED,
    REPLACED,
    TOO_MANY_TRIES
}
