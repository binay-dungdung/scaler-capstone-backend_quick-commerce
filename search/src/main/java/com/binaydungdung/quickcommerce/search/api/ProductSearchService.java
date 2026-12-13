package com.binaydungdung.quickcommerce.search.api;

import com.binaydungdung.quickcommerce.catalog.api.Paging;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;

import java.util.List;

/**
 * Product search for customers. Answers come from the search index, which forgives typos, knows words that mean the
 * same (dahi and curd), matches the start of words and, given the customer's store, puts the products that store has
 * in stock first. While the index is off, not built yet or failing, answers come from the catalog's database search
 * instead: exact word starts only, and stock does not change the order. Only active products are found. Text with no
 * letters or digits finds nothing.
 */
public interface ProductSearchService {

    /** storeId may be null; then inStock is null on every product and stock does not change the order. */
    ProductSearchPage searchProducts(String text, StoreId storeId, Paging paging);

    /** Products whose words start with the text typed so far, best first, for a search box. storeId may be null. */
    List<FoundProduct> suggestProducts(String text, StoreId storeId, int limit);
}
