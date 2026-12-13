package com.binaydungdung.quickcommerce.search.services;

import co.elastic.clients.elasticsearch._types.ElasticsearchException;
import co.elastic.clients.elasticsearch._types.ErrorResponse;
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
import com.binaydungdung.quickcommerce.search.api.SearchSource;
import com.binaydungdung.quickcommerce.search.models.IndexedProduct;
import com.binaydungdung.quickcommerce.shared.domain.money.Money;
import com.binaydungdung.quickcommerce.shared.testing.MovableClock;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.ConnectException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class DefaultProductSearchServiceTest {

    private static final Duration PAUSE = Duration.ofSeconds(10);
    private static final StoreId STORE = new StoreId(UUID.fromString("8a0f6f43-4b8e-4f0e-9a52-3f1d0c6d2b11"));
    private static final UUID MILK_ID = UUID.fromString("6b7e0c55-1f3a-4f7e-8d2b-6c0a9e4d1a01");
    private static final UUID CURD_ID = UUID.fromString("6b7e0c55-1f3a-4f7e-8d2b-6c0a9e4d1a02");
    private static final IndexedProduct INDEXED_MILK = new IndexedProduct(MILK_ID, "Taaza Toned Milk", "Amul",
            "500 ml", new BigDecimal("29.00"), new BigDecimal("27.50"), "INR", List.of(STORE.value().toString()));
    private static final ProductSummary MILK = new ProductSummary(new ProductId(MILK_ID), "Taaza Toned Milk", "Amul",
            "500 ml", Money.inr(new BigDecimal("29.00")), Money.inr(new BigDecimal("27.50")));
    private static final ProductSummary CURD = new ProductSummary(new ProductId(CURD_ID), "Fresh Curd", null,
            "400 g", Money.inr(new BigDecimal("35.00")), Money.inr(new BigDecimal("35.00")));

    private final ProductIndex index = mock(ProductIndex.class);
    private final SearchIndexBuilder builder = mock(SearchIndexBuilder.class);
    private final CatalogService catalog = mock(CatalogService.class);
    private final InventoryService inventory = mock(InventoryService.class);
    private final MovableClock clock = new MovableClock(Instant.parse("2026-12-12T10:00:00Z"));
    private final SimpleMeterRegistry meters = new SimpleMeterRegistry();
    private final DefaultProductSearchService service =
            new DefaultProductSearchService(index, builder, catalog, inventory, PAUSE, clock, meters);

    @BeforeEach
    void indexIsReady() {
        when(builder.isReady()).thenReturn(true);
    }

    @Test
    void searchProductsWhenIndexIsReadyShouldUseIndex() throws IOException {
        when(index.search("amul mlik", STORE.value(), 20, 11)).thenReturn(List.of(INDEXED_MILK));

        ProductSearchPage page = service.searchProducts("amul mlik", STORE, new Paging(2, 10));

        assertThat(page.source()).isEqualTo(SearchSource.SEARCH_INDEX);
        assertThat(page.products()).containsExactly(new FoundProduct(new ProductId(MILK_ID), "Taaza Toned Milk",
                "Amul", "500 ml", Money.inr(new BigDecimal("29.00")), Money.inr(new BigDecimal("27.50")), true));
        assertThat(page.page()).isEqualTo(2);
        assertThat(page.hasMore()).isFalse();
        verifyNoInteractions(catalog);
        assertThat(meters.counter("search.requests", "kind", "search", "source", "search_index").count())
                .isEqualTo(1);
    }

    @Test
    void searchProductsWhenIndexFindsOneMoreThanPageShouldSayHasMore() throws IOException {
        when(index.search("milk", null, 0, 2)).thenReturn(List.of(INDEXED_MILK, INDEXED_MILK));

        ProductSearchPage page = service.searchProducts("milk", null, new Paging(0, 1));

        assertThat(page.products()).hasSize(1);
        assertThat(page.products().get(0).inStock()).isNull();
        assertThat(page.hasMore()).isTrue();
    }

    @Test
    void searchProductsWhenIndexIsNotReadyShouldUseDatabase() {
        when(builder.isReady()).thenReturn(false);
        when(catalog.searchProducts("milk", new Paging(0, 20))).thenReturn(new ProductPage(List.of(MILK), 0, 20,
                false));

        ProductSearchPage page = service.searchProducts("milk", null, new Paging(0, 20));

        assertThat(page.source()).isEqualTo(SearchSource.DATABASE);
        assertThat(page.products()).extracting(FoundProduct::name).containsExactly("Taaza Toned Milk");
        verifyNoInteractions(index);
    }

    @Test
    void searchProductsWhenIndexFailsShouldUseDatabaseAndPause() throws IOException {
        when(index.search(any(), any(), anyInt(), anyInt())).thenThrow(new ConnectException("Connection refused"));
        when(catalog.searchProducts(any(), any())).thenReturn(new ProductPage(List.of(MILK), 0, 20, false));

        ProductSearchPage first = service.searchProducts("milk", null, new Paging(0, 20));
        clock.moveBy(PAUSE.minusSeconds(1));
        ProductSearchPage second = service.searchProducts("milk", null, new Paging(0, 20));

        assertThat(first.source()).isEqualTo(SearchSource.DATABASE);
        assertThat(second.source()).isEqualTo(SearchSource.DATABASE);
        verify(index, times(1)).search(any(), any(), anyInt(), anyInt());
        assertThat(meters.counter("search.requests", "kind", "search", "source", "database").count()).isEqualTo(2);
    }

    @Test
    void searchProductsWhenPauseIsOverShouldTryIndexAgain() throws IOException {
        when(index.search(any(), any(), anyInt(), anyInt()))
                .thenThrow(new ElasticsearchException("search", ErrorResponse.of(error -> error.status(503)
                        .error(cause -> cause.type("no_shard_available_action_exception").reason("down")))))
                .thenReturn(List.of(INDEXED_MILK));
        when(catalog.searchProducts(any(), any())).thenReturn(new ProductPage(List.of(MILK), 0, 20, false));

        service.searchProducts("milk", null, new Paging(0, 20));
        clock.moveBy(PAUSE.plusSeconds(1));
        ProductSearchPage page = service.searchProducts("milk", null, new Paging(0, 20));

        assertThat(page.source()).isEqualTo(SearchSource.SEARCH_INDEX);
    }

    @Test
    void searchProductsWhenDatabaseAnswersForStoreShouldMarkStock() {
        when(builder.isReady()).thenReturn(false);
        when(catalog.searchProducts(any(), any())).thenReturn(new ProductPage(List.of(MILK, CURD), 0, 20, true));
        when(inventory.checkAvailability(STORE, List.of(MILK.id(), CURD.id()))).thenReturn(List.of(
                new ProductAvailability(MILK.id(), Availability.FEW_LEFT),
                new ProductAvailability(CURD.id(), Availability.OUT_OF_STOCK)));

        ProductSearchPage page = service.searchProducts("m", STORE, new Paging(0, 20));

        assertThat(page.products()).extracting(FoundProduct::inStock).containsExactly(true, false);
        assertThat(page.hasMore()).isTrue();
    }

    @Test
    void searchProductsWhenPageIsPastIndexWindowShouldReturnEmptyPage() throws IOException {
        ProductSearchPage page = service.searchProducts("milk", null, new Paging(200, 50));

        assertThat(page.products()).isEmpty();
        assertThat(page.hasMore()).isFalse();
        verify(index, never()).search(any(), any(), anyInt(), anyInt());
        verifyNoInteractions(catalog);
    }

    @Test
    void searchProductsWhenTextHasNoLettersOrDigitsShouldFindNothing() {
        ProductSearchPage page = service.searchProducts("&&& --", STORE, new Paging(0, 20));

        assertThat(page.products()).isEmpty();
        verifyNoInteractions(index, catalog);
    }

    @Test
    void suggestProductsWhenIndexIsReadyShouldUseIndex() throws IOException {
        when(index.suggest("amul g", STORE.value(), 8)).thenReturn(List.of(INDEXED_MILK));

        List<FoundProduct> found = service.suggestProducts("amul g", STORE, 8);

        assertThat(found).extracting(FoundProduct::name).containsExactly("Taaza Toned Milk");
        assertThat(found.get(0).inStock()).isTrue();
    }

    @Test
    void suggestProductsWhenIndexFailsShouldUseDatabase() throws IOException {
        when(index.suggest(any(), any(), anyInt())).thenThrow(new IOException("timed out"));
        when(catalog.searchProducts(eq("tona"), eq(new Paging(0, 5))))
                .thenReturn(new ProductPage(List.of(MILK), 0, 5, false));

        List<FoundProduct> found = service.suggestProducts("tona", null, 5);

        assertThat(found).extracting(FoundProduct::name).containsExactly("Taaza Toned Milk");
        assertThat(meters.counter("search.requests", "kind", "suggest", "source", "database").count()).isEqualTo(1);
    }
}
