package com.binaydungdung.quickcommerce.liveupdates.services;

/** Why a stream could not be opened. */
public enum OpenFailure {
    /** This server's Kafka consumer has no partitions yet (starting, or stopping), so it would miss updates. */
    NOT_READY,
    /** This server has live-updates.max-streams open. */
    SERVER_FULL,
    /** The caller has live-updates.max-streams-per-account open on this server. */
    TOO_MANY_FOR_ACCOUNT
}
