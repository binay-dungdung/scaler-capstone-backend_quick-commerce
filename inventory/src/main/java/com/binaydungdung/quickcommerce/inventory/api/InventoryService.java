package com.binaydungdung.quickcommerce.inventory.api;

import com.binaydungdung.quickcommerce.catalog.api.Paging;
import com.binaydungdung.quickcommerce.catalog.api.ProductId;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/**
 * How many units of each product every store has. On hand is what is on the store's shelves. Reserved is the part of
 * it held for orders that are not picked yet, and available is on hand minus reserved: what can still be sold. A store
 * never sells more than it has, even when many customers check out the same product at the same moment.
 */
public interface InventoryService {

    /** Adds units that arrived at the store. Fails when the store or the product does not exist. */
    Result<StockLevel, ReceiveStockFailure> receiveStock(ReceiveStockCommand command);

    /** Removes units that can no longer be sold. Only available units can be written off. */
    Result<StockLevel, WriteOffFailure> writeOffStock(WriteOffStockCommand command);

    /** Empty when the store has never had the product. */
    Optional<StockLevel> findStockLevel(StoreId storeId, ProductId productId);

    /**
     * Every change to the store's stock of the product, newest first: who received or wrote off units, and which
     * reservation held, picked or gave back units. Empty for a product the store has never had.
     */
    StockMovementPage listMovements(StoreId storeId, ProductId productId, Paging paging);

    /** One answer per product, in the order asked. A product the store has never had is out of stock. */
    List<ProductAvailability> checkAvailability(StoreId storeId, Collection<ProductId> productIds);

    /**
     * Every store's stock of the products, ordered by product and then store, each as the {@link InStockChanged} event
     * would describe it now. Stores that never had a product are left out. For rebuilding read copies such as the
     * search index.
     */
    List<InStockChanged> currentStockOf(Collection<ProductId> productIds);

    /**
     * Holds units of every item for one order until it is picked, released or the hold runs out. Either every item is
     * held or none is; a failure lists every item the store has too few of.
     */
    Result<ReservationDetails, ReserveStockFailure> reserveStock(ReserveStockCommand command);

    /**
     * The order was placed: its units stay held until it is picked or released, and the hold no longer runs out.
     * Fails when the hold has already run out, even if the expiry job has not ended it yet.
     */
    Result<ReservationDetails, ReservationFailure> holdUntilPicked(ReservationId id);

    /** The order was picked: its units leave the store. Fails when the hold has run out. */
    Result<ReservationDetails, ReservationFailure> markPicked(ReservationId id);

    /** The order will not be picked: its units become available again. */
    Result<ReservationDetails, ReservationFailure> releaseReservation(ReservationId id);

    Optional<ReservationDetails> findReservation(ReservationId id);
}