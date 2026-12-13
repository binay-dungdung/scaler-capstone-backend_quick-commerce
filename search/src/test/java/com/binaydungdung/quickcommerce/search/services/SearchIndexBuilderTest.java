package com.binaydungdung.quickcommerce.search.services;

import com.binaydungdung.quickcommerce.catalog.api.CatalogService;
import com.binaydungdung.quickcommerce.catalog.api.ProductChanged;
import com.binaydungdung.quickcommerce.catalog.api.ProductId;
import com.binaydungdung.quickcommerce.inventory.api.InStockChanged;
import com.binaydungdung.quickcommerce.inventory.api.InventoryService;
import com.binaydungdung.quickcommerce.messaging.api.JobLease;
import com.binaydungdung.quickcommerce.search.api.RebuildStart;
import com.binaydungdung.quickcommerce.search.configs.SearchProperties;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.ConnectException;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SearchIndexBuilderTest {

    private static final Instant NOW = Instant.parse("2026-12-12T10:00:00Z");
    private static final SearchProperties ON = new SearchProperties(
            new SearchProperties.Index(true, "products", 1, 0, null), new SearchProperties.Rebuild(2, null), null);
    private static final SearchProperties OFF = new SearchProperties(null, null, null);

    private final ProductIndex index = mock(ProductIndex.class);
    private final CatalogService catalog = mock(CatalogService.class);
    private final InventoryService inventory = mock(InventoryService.class);
    private final JobLease lease = mock(JobLease.class);

    @Test
    void checkIndexWhenAliasIsOnIndexShouldBeReadyWithoutRebuilding() throws IOException {
        when(index.aliasIsHere()).thenReturn(true);
        SearchIndexBuilder builder = builder(ON);

        builder.checkIndex();

        assertThat(builder.isReady()).isTrue();
        verify(index).createIfMissing();
        verify(lease, never()).tryHold(anyString(), anyString(), any());
    }

    @Test
    void checkIndexWhenAliasIsElsewhereShouldRebuildInBatchesThenMoveAlias() throws IOException {
        ProductChanged first = product();
        ProductChanged second = product();
        ProductChanged third = product();
        InStockChanged stock = InStockChanged.of(UUID.randomUUID(), first.productId(), true, 3, NOW);
        when(index.aliasIsHere()).thenReturn(false);
        when(lease.tryHold(eq(SearchIndexBuilder.LEASE), anyString(), eq(Duration.ofMinutes(2)))).thenReturn(true);
        when(catalog.currentProducts(isNull(), eq(2))).thenReturn(List.of(first, second));
        when(catalog.currentProducts(new ProductId(second.productId()), 2)).thenReturn(List.of(third));
        when(inventory.currentStockOf(List.of(new ProductId(first.productId()), new ProductId(second.productId()))))
                .thenReturn(List.of(stock));
        when(inventory.currentStockOf(List.of(new ProductId(third.productId())))).thenReturn(List.of());
        SearchIndexBuilder builder = builder(ON);

        builder.checkIndex();

        var order = inOrder(index, lease);
        order.verify(index).write(List.of(first, second), List.of(stock));
        order.verify(index).write(List.of(third), List.of());
        order.verify(index).moveAliasHere();
        order.verify(lease).release(eq(SearchIndexBuilder.LEASE), anyString());
        assertThat(builder.isReady()).isTrue();
    }

    @Test
    void checkIndexWhenAnotherInstanceRebuildsShouldStayNotReady() throws IOException {
        when(index.aliasIsHere()).thenReturn(false);
        when(lease.tryHold(anyString(), anyString(), any())).thenReturn(false);
        SearchIndexBuilder builder = builder(ON);

        builder.checkIndex();

        assertThat(builder.isReady()).isFalse();
        verify(catalog, never()).currentProducts(any(), eq(2));
        verify(index, never()).moveAliasHere();
    }

    @Test
    void checkIndexWhenElasticsearchIsDownShouldStayNotReadyAndTryAgainLater() throws IOException {
        doThrow(new ConnectException("Connection refused")).doNothing().when(index).createIfMissing();
        when(index.aliasIsHere()).thenReturn(true);
        SearchIndexBuilder builder = builder(ON);

        builder.checkIndex();
        assertThat(builder.isReady()).isFalse();

        builder.checkIndex();
        assertThat(builder.isReady()).isTrue();
    }

    @Test
    void checkIndexWhenIndexIsOffShouldDoNothing() throws IOException {
        SearchIndexBuilder builder = builder(OFF);

        builder.checkIndex();

        assertThat(builder.isReady()).isFalse();
        verify(index, never()).createIfMissing();
    }

    @Test
    void startRebuildWhenIndexIsOffShouldSayIndexOff() {
        assertThat(builder(OFF).startRebuild()).isEqualTo(RebuildStart.INDEX_OFF);
    }

    @Test
    void startRebuildShouldRebuildInBackground() throws Exception {
        when(lease.tryHold(anyString(), anyString(), any())).thenReturn(true);
        when(catalog.currentProducts(any(), eq(2))).thenReturn(List.of());
        SearchIndexBuilder builder = builder(ON);

        assertThat(builder.startRebuild()).isEqualTo(RebuildStart.STARTED);

        verify(index, timeout(5000)).moveAliasHere();
        builder.stop();
        assertThat(builder.isReady()).isTrue();
        assertThat(builder.status().rebuilding()).isFalse();
    }

    @Test
    void startRebuildWhenOneIsRunningShouldSayAlreadyRunning() throws Exception {
        when(lease.tryHold(anyString(), anyString(), any())).thenReturn(true);
        when(catalog.currentProducts(any(), eq(2))).thenAnswer(invocation -> {
            Thread.sleep(300);
            return List.of();
        });
        SearchIndexBuilder builder = builder(ON);

        assertThat(builder.startRebuild()).isEqualTo(RebuildStart.STARTED);
        assertThat(builder.startRebuild()).isEqualTo(RebuildStart.ALREADY_RUNNING);
        builder.stop();
    }

    @Test
    void statusShouldNameIndexAndAlias() {
        when(index.index()).thenReturn("products-v1");
        when(index.alias()).thenReturn("products");

        assertThat(builder(ON).status().index()).isEqualTo("products-v1");
        assertThat(builder(ON).status().alias()).isEqualTo("products");
        assertThat(builder(ON).status().enabled()).isTrue();
        assertThat(builder(OFF).status().enabled()).isFalse();
    }

    private SearchIndexBuilder builder(SearchProperties properties) {
        return new SearchIndexBuilder(index, catalog, inventory, lease, properties);
    }

    private static ProductChanged product() {
        UUID id = UUID.randomUUID();
        return new ProductChanged(UUID.randomUUID(), NOW, id, Optional.empty(), id, 0, "Taaza Toned Milk", "Amul",
                null, "500 ml", UUID.randomUUID(), "Milk", null, null, new BigDecimal("29.00"),
                new BigDecimal("27.50"), "INR", 5, true, NOW);
    }
}
