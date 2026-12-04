package com.binaydungdung.quickcommerce.inventory.api;

public sealed interface ReservationFailure {

    record NotFound(ReservationId id) implements ReservationFailure {
    }

    /** The reservation already ended: it was picked, released or expired. */
    record AlreadyEnded(ReservationId id, ReservationStatus status) implements ReservationFailure {
    }

    /** The hold ran out before the order was picked. The units go back to the store's available stock. */
    record HoldRanOut(ReservationId id) implements ReservationFailure {
    }
}