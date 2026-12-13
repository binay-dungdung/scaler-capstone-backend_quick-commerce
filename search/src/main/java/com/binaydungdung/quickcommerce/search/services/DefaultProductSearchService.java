package com.binaydungdung.quickcommerce.search.services;

import co.elastic.clients.elasticsearch._types.ElasticsearchException;
import com.binaydungdung.quickcommerce.catalog.api.CatalogService;
import com.binaydungdung.quickcommerce.catalog.api.Paging;
import com.binaydungdung.quickcommerce.catalog.api.ProductId;
import com.binaydungdung.quickcommerce.catalog.api.ProductPage;
import com.binaydungdung.quickcommerce.catalog.api.ProductSummary;
import com.binaydungdung.quickcommerce.inventory.api.Availability;
import com.binaydungdung.quickcommerce.inventory.api.InventoryService;
import com.binaydungdung.quickcommerce.inventory.api.ProductAvailability;
import com.binaydungdung.quickcommerce.search.api.FoundProduct;
import com.binaydungdung.quickcommerce.search.api.ProductSearchPage;
import com.binaydungdung.quickcommerce.search.api.ProductSearchService;
import com.binaydungdung.quickcommerce.search.api.SearchSource;
import com.binaydungdung.quickcommerce.search.models.IndexedProduct;
import com.binaydungdung.quickcommerce.shared.domain.money.Money;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Currency;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Asks the search index first while it is ready, and the catalog's database search otherwise. A failed index call
 * (no answer, a timeout, an error from Elasticsearch) is logged, the database answers instead, and the index is left
 * alone for pauseAfterFailure, so a down cluster costs one timeout per pause and not one per request. The database
 * search marks which products the store has in stock but cannot put them first, because it does not know stock.
 * Counts searches by kind (search, suggest) and source in search.requests.
 */
public class DefaultProductSearchService implements ProductSearchService {

    private static final Logger log = LoggerFactory.getLogger(DefaultProductSearchService.class);
    private static final Pattern LETTER_OR_DIGIT = Pattern.compile("[\\p{L}\\p{N}]");

    private final ProductIndex index;
    private final SearchIndexBuilder builder;
    private final CatalogService catalog;
    private final InventoryService inventory;
    private final Duration pauseAfterFailure;
    private final Clock clock;
    private final MeterRegistry meters;
    private volatile Instant pausedUntil = Instant.MIN;

    public DefaultProductSearchService(ProductIndex index, SearchIndexBuilder builder, CatalogService catalog,
                                       InventoryService inventory, Duration pauseAfterFailure, Clock clock,
                                       MeterRegistry meters) {
        this.index = index;
        this.builder = builder;
        this.catalog = catalog;
        this.inventory = inventory;
        this.pauseAfterFailure = pauseAfterFailure;
        this.clock = clock;
        this.meters = meters;
    }

    @Override
    public ProductSearchPage searchProducts(String text, StoreId storeId, Paging paging) {
        if (!LETTER_OR_DIGIT.matcher(text).find()) {
            return new ProductSearchPage(List.of(), paging.page(), paging.size(), false,
                    indexUsable() ? SearchSource.SEARCH_INDEX : SearchSource.DATABASE);
        }
        if (indexUsable()) {
            if (paging.offset() + paging.size() + 1 > ProductIndex.MAX_RESULT_WINDOW) {
                count("search", SearchSource.SEARCH_INDEX);
                return new ProductSearchPage(List.of(), paging.page(), paging.size(), false,
                        SearchSource.SEARCH_INDEX);
            }
            try {
                List<IndexedProduct> found = index.search(text, storeId == null ? null : storeId.value(),
                        paging.offset(), paging.size() + 1);
                count("search", SearchSource.SEARCH_INDEX);
                return new ProductSearchPage(found.stream().limit(paging.size())
                        .map(product -> found(product, storeId)).toList(),
                        paging.page(), paging.size(), found.size() > paging.size(), SearchSource.SEARCH_INDEX);
            } catch (IOException | ElasticsearchException e) {
                indexFailed(e);
            }
        }
        ProductPage page = catalog.searchProducts(text, paging);
        count("search", SearchSource.DATABASE);
        return new ProductSearchPage(fromDatabase(page.products(), storeId), page.page(), page.size(),
                page.hasMore(), SearchSource.DATABASE);
    }

    @Override
    public List<FoundProduct> suggestProducts(String text, StoreId storeId, int limit) {
        if (!LETTER_OR_DIGIT.matcher(text).find()) {
            return List.of();
        }
        if (indexUsable()) {
            try {
                List<FoundProduct> found = index.suggest(text, storeId == null ? null : storeId.value(), limit)
                        .stream().map(product -> found(product, storeId)).toList();
                count("suggest", SearchSource.SEARCH_INDEX);
                return found;
            } catch (IOException | ElasticsearchException e) {
                indexFailed(e);
            }
        }
        count("suggest", SearchSource.DATABASE);
        return fromDatabase(catalog.searchProducts(text, new Paging(0, limit)).products(), storeId);
    }

    private boolean indexUsable() {
        return builder.isReady() && clock.instant().isAfter(pausedUntil);
    }

    private void indexFailed(Exception e) {
        pausedUntil = clock.instant().plus(pauseAfterFailure);
        log.warn("The search index failed, so searches use the database for the next {}", pauseAfterFailure, e);
    }

    private List<FoundProduct> fromDatabase(List<ProductSummary> products, StoreId storeId) {
        if (storeId == null || products.isEmpty()) {
            return products.stream().map(product -> found(product, null)).toList();
        }
        Map<ProductId, Availability> availability = inventory.checkAvailability(storeId,
                        products.stream().map(ProductSummary::id).toList()).stream()
                .collect(Collectors.toMap(ProductAvailability::productId, ProductAvailability::availability));
        return products.stream()
                .map(product -> found(product, availability.get(product.id()) != Availability.OUT_OF_STOCK))
                .toList();
    }

    private static FoundProduct found(IndexedProduct product, StoreId storeId) {
        Currency currency = Currency.getInstance(product.currency());
        return new FoundProduct(new ProductId(product.productId()), product.name(), product.brand(),
                product.packSize(), new Money(product.mrp(), currency), new Money(product.price(), currency),
                storeId == null ? null : product.inStockAt(storeId.value()));
    }

    private static FoundProduct found(ProductSummary product, Boolean inStock) {
        return new FoundProduct(product.id(), product.name(), product.brand(), product.packSize(), product.mrp(),
                product.price(), inStock);
    }

    private void count(String kind, SearchSource source) {
        Counter.builder("search.requests")
                .description("Product searches, by kind and by where the results came from")
                .tag("kind", kind)
                .tag("source", source.name().toLowerCase())
                .register(meters)
                .increment();
    }
}
