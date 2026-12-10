package com.binaydungdung.quickcommerce.inventory.api;

import java.util.List;

public record StockMovementPage(List<StockMovementDetails> movements, int page, int size, boolean hasMore) {

    public StockMovementPage {
        movements = List.copyOf(movements);
    }
}
