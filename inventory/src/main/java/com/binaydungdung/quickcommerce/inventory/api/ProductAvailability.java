package com.binaydungdung.quickcommerce.inventory.api;

import com.binaydungdung.quickcommerce.catalog.api.ProductId;

public record ProductAvailability(ProductId productId, Availability availability) {
}