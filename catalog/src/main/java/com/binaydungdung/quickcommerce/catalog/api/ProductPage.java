package com.binaydungdung.quickcommerce.catalog.api;

import java.util.List;

/** One page of products. {@code hasMore} says whether the next page has any. */
public record ProductPage(List<ProductSummary> products, int page, int size, boolean hasMore) {
}