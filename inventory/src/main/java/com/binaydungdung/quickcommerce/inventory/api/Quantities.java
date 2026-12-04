package com.binaydungdung.quickcommerce.inventory.api;

final class Quantities {

    private Quantities() {
    }

    static void require(int quantity, int max) {
        if (quantity < 1 || quantity > max) {
            throw new IllegalArgumentException("quantity must be between 1 and " + max + ", was " + quantity);
        }
    }
}