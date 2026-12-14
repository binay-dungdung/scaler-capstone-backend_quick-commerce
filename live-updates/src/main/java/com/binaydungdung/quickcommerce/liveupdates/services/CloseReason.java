package com.binaydungdung.quickcommerce.liveupdates.services;

/**
 * Why a stream ended. The ones the client is told about come as a reconnect event, with the reason, just before the
 * stream ends: the client reconnects and gets a fresh snapshot.
 */
public enum CloseReason {
    /** The order reached its final status; the client has seen it and should not reconnect. */
    FINISHED(false),
    /** The caller's access token is about to expire; reconnect with a new one. */
    ACCESS_TOKEN_EXPIRING(true),
    /** The stream reached live-updates.max-stream-duration. */
    MAX_DURATION(true),
    /** The server is shutting down; reconnect, and the load balancer sends the client to another server. */
    SERVER_STOPPING(true),
    /** This server's Kafka consumer lost its partitions for a while, so updates may have been missed. */
    UPDATES_INTERRUPTED(true),
    /** The client fell live-updates.queue-size updates behind. It is not told, since it is not reading. */
    TOO_SLOW(false),
    /** The client went away. */
    CLIENT_GONE(false);

    private final boolean toldToClient;

    CloseReason(boolean toldToClient) {
        this.toldToClient = toldToClient;
    }

    public boolean toldToClient() {
        return toldToClient;
    }

    public String tag() {
        return name().toLowerCase().replace('_', '-');
    }
}
