package com.binaydungdung.quickcommerce.search.api;

import java.util.List;

/** One page of search results. {@code hasMore} says whether the next page has any; source says where they came from. */
public record ProductSearchPage(List<FoundProduct> products, int page, int size, boolean hasMore,
                                SearchSource source) {
}
