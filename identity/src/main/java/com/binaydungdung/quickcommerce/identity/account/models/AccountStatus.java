package com.binaydungdung.quickcommerce.identity.account.models;

public enum AccountStatus {
    ACTIVE,
    LOCKED,
    /** Deleted on request: the row stays, with nothing in it that names the person. */
    DELETED
}