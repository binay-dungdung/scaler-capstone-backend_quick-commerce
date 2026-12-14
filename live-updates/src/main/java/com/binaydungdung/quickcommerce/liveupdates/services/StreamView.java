package com.binaydungdung.quickcommerce.liveupdates.services;

import java.util.List;

/**
 * What one stream's client has been shown, and what to show it next. The stream calls it from one thread at a time,
 * in the order updates arrived, so a view keeps its state in plain fields. Every update is the whole state of an order
 * or a delivery, so a view drops one that is not newer than what it has shown: Kafka can hand over the same event
 * twice, and an event can arrive after the snapshot that already had it.
 */
public interface StreamView {

    /** The events to send for the update, in order; empty when the client has it already or it is not for them. */
    List<LiveEvent> render(Object update);

    /** True once there is nothing more to show; the stream ends after the events of the last update. */
    default boolean finished() {
        return false;
    }

    /** The last event, sent before a finished stream ends. */
    default LiveEvent lastEvent() {
        return null;
    }
}
