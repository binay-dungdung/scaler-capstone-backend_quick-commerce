package com.binaydungdung.quickcommerce.inventory.api;

public sealed interface WriteOffFailure {

    /** Fewer units are available than were to be written off. Reserved units cannot be written off. */
    record NotEnoughStock(int available) implements WriteOffFailure {
    }
}