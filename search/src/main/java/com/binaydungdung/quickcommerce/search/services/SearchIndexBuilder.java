package com.binaydungdung.quickcommerce.search.services;

import co.elastic.clients.elasticsearch._types.ElasticsearchException;
import com.binaydungdung.quickcommerce.catalog.api.CatalogService;
import com.binaydungdung.quickcommerce.catalog.api.ProductChanged;
import com.binaydungdung.quickcommerce.catalog.api.ProductId;
import com.binaydungdung.quickcommerce.inventory.api.InStockChanged;
import com.binaydungdung.quickcommerce.inventory.api.InventoryService;
import com.binaydungdung.quickcommerce.messaging.api.JobLease;
import com.binaydungdung.quickcommerce.search.api.RebuildStart;
import com.binaydungdung.quickcommerce.search.api.SearchIndexService;
import com.binaydungdung.quickcommerce.search.api.SearchIndexStatus;
import com.binaydungdung.quickcommerce.search.configs.SearchProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

import java.io.IOException;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Gets the index ready and rebuilds it. Until this instance has seen the alias on the current version's index, it is
 * not ready, and searches go to the database. Each check creates the index if it is missing; if the alias is not on
 * it, the instance rebuilds it and then moves the alias, so searches never read a half-built index. A new index
 * version is built the same way next to the old one, which searches keep reading until the move.
 * <p>
 * A rebuild reads every product from the catalog in id order, with every store's stock of those products, and writes
 * them in batches. Only one instance rebuilds at a time, holding the search-index-rebuild lease, which it renews after
 * every batch; another instance that checks meanwhile finds the lease taken and tries again at its next check.
 * Events go on updating the index during a rebuild; the index keeps the newer version of each product and stock.
 */
public class SearchIndexBuilder implements SearchIndexService {

    static final String LEASE = "search-index-rebuild";

    private static final Logger log = LoggerFactory.getLogger(SearchIndexBuilder.class);

    private final ProductIndex index;
    private final CatalogService catalog;
    private final InventoryService inventory;
    private final JobLease lease;
    private final SearchProperties properties;
    private final String holder = "search-" + UUID.randomUUID();
    private final AtomicBoolean ready = new AtomicBoolean();
    private final AtomicBoolean rebuilding = new AtomicBoolean();
    private final ExecutorService background = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "search-index-rebuild");
        thread.setDaemon(true);
        return thread;
    });

    public SearchIndexBuilder(ProductIndex index, CatalogService catalog, InventoryService inventory,
                              JobLease lease, SearchProperties properties) {
        this.index = index;
        this.catalog = catalog;
        this.inventory = inventory;
        this.lease = lease;
        this.properties = properties;
    }

    public boolean isReady() {
        return properties.index().enabled() && ready.get();
    }

    @Override
    public SearchIndexStatus status() {
        return new SearchIndexStatus(properties.index().enabled(), isReady(), index.index(), index.alias(),
                rebuilding.get());
    }

    /** Runs on a schedule only where scheduling is turned on, which is the server. */
    @Scheduled(fixedDelayString = "${search.index.check-interval:PT30S}")
    public void checkIndex() {
        if (!properties.index().enabled() || ready.get() || !rebuilding.compareAndSet(false, true)) {
            return;
        }
        try {
            index.createIfMissing();
            if (index.aliasIsHere()) {
                ready.set(true);
                log.info("The search index {} is ready", index.index());
                return;
            }
            rebuild();
        } catch (IOException | RuntimeException e) {
            log.warn("Could not get the search index {} ready; trying again at the next check", index.index(), e);
        } finally {
            rebuilding.set(false);
        }
    }

    @Override
    public RebuildStart startRebuild() {
        if (!properties.index().enabled()) {
            return RebuildStart.INDEX_OFF;
        }
        if (!rebuilding.compareAndSet(false, true)) {
            return RebuildStart.ALREADY_RUNNING;
        }
        background.execute(() -> {
            try {
                index.createIfMissing();
                rebuild();
            } catch (IOException | RuntimeException e) {
                log.error("Rebuilding the search index {} failed", index.index(), e);
            } finally {
                rebuilding.set(false);
            }
        });
        return RebuildStart.STARTED;
    }

    /** Returns false without doing anything when another instance holds the lease. */
    boolean rebuild() throws IOException {
        SearchProperties.Rebuild settings = properties.rebuild();
        if (!lease.tryHold(LEASE, holder, settings.leaseFor())) {
            log.info("Another instance is rebuilding the search index {}", index.index());
            return false;
        }
        try {
            log.info("Rebuilding the search index {}", index.index());
            int products = 0;
            ProductId after = null;
            while (true) {
                List<ProductChanged> batch = catalog.currentProducts(after, settings.batchSize());
                if (batch.isEmpty()) {
                    break;
                }
                List<InStockChanged> stock = inventory.currentStockOf(batch.stream()
                        .map(product -> new ProductId(product.productId()))
                        .toList());
                index.write(batch, stock);
                products += batch.size();
                after = new ProductId(batch.get(batch.size() - 1).productId());
                if (!lease.tryHold(LEASE, holder, settings.leaseFor())) {
                    throw new IllegalStateException("Lost the search index rebuild lease after " + products
                            + " products");
                }
                if (batch.size() < settings.batchSize()) {
                    break;
                }
            }
            index.moveAliasHere();
            ready.set(true);
            log.info("Rebuilt the search index {} with {} products; searches read it now", index.index(), products);
            return true;
        } catch (ElasticsearchException e) {
            throw new IOException("Elasticsearch refused a rebuild request", e);
        } finally {
            lease.release(LEASE, holder);
        }
    }

    /** Waits a moment for a running rebuild, so the app does not stop in the middle of a batch. */
    public void stop() throws InterruptedException {
        background.shutdown();
        background.awaitTermination(10, TimeUnit.SECONDS);
    }
}
