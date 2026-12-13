package com.binaydungdung.quickcommerce.inventory.services;

import com.binaydungdung.quickcommerce.catalog.api.CatalogService;
import com.binaydungdung.quickcommerce.catalog.api.Paging;
import com.binaydungdung.quickcommerce.catalog.api.ProductId;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.inventory.api.Availability;
import com.binaydungdung.quickcommerce.inventory.api.InStockChanged;
import com.binaydungdung.quickcommerce.inventory.api.InventoryService;
import com.binaydungdung.quickcommerce.inventory.api.MovementKind;
import com.binaydungdung.quickcommerce.inventory.api.ProductAvailability;
import com.binaydungdung.quickcommerce.inventory.api.ReceiveStockCommand;
import com.binaydungdung.quickcommerce.inventory.api.ReceiveStockFailure;
import com.binaydungdung.quickcommerce.inventory.api.ReservationDetails;
import com.binaydungdung.quickcommerce.inventory.api.ReservationFailure;
import com.binaydungdung.quickcommerce.inventory.api.ReservationId;
import com.binaydungdung.quickcommerce.inventory.api.ReservationItem;
import com.binaydungdung.quickcommerce.inventory.api.ReservationStatus;
import com.binaydungdung.quickcommerce.inventory.api.ReserveStockCommand;
import com.binaydungdung.quickcommerce.inventory.api.ReserveStockFailure;
import com.binaydungdung.quickcommerce.inventory.api.StockLevel;
import com.binaydungdung.quickcommerce.inventory.api.StockMovementDetails;
import com.binaydungdung.quickcommerce.inventory.api.StockMovementPage;
import com.binaydungdung.quickcommerce.inventory.api.WriteOffFailure;
import com.binaydungdung.quickcommerce.inventory.api.WriteOffStockCommand;
import com.binaydungdung.quickcommerce.inventory.configs.InventoryProperties;
import com.binaydungdung.quickcommerce.inventory.models.Reservation;
import com.binaydungdung.quickcommerce.inventory.models.ReservedItem;
import com.binaydungdung.quickcommerce.inventory.models.Stock;
import com.binaydungdung.quickcommerce.inventory.models.StockMovement;
import com.binaydungdung.quickcommerce.inventory.repositories.ReservationRepository;
import com.binaydungdung.quickcommerce.inventory.repositories.StockMovementRepository;
import com.binaydungdung.quickcommerce.inventory.repositories.StockRepository;
import com.binaydungdung.quickcommerce.shared.audit.AuditRecorded;
import com.binaydungdung.quickcommerce.shared.audit.AuditTarget;
import com.binaydungdung.quickcommerce.shared.domain.events.DomainEventPublisher;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreNetworkService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Slice;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Stock counts change only through StockRepository's guarded statements, and every change is written to the stock
 * movements in the same transaction. Rows are changed in order of store id and then product id, so two transactions
 * never wait on each other. A product is FEW_LEFT when at most fewLeftAt units are available. A change that takes a
 * store's available units of a product to zero, or up from zero, publishes {@link InStockChanged} in the same
 * transaction; picking never does, because it takes units that were already held.
 */
@Service
@Transactional(readOnly = true)
public class DefaultInventoryService implements InventoryService {

    private static final Logger log = LoggerFactory.getLogger(DefaultInventoryService.class);
    private static final Comparator<ReservationItem> BY_PRODUCT =
            Comparator.comparing(item -> item.productId().value());

    private final StockRepository stock;
    private final StockMovementRepository movements;
    private final ReservationRepository reservations;
    private final StoreNetworkService stores;
    private final CatalogService catalog;
    private final DomainEventPublisher events;
    private final int fewLeftAt;
    private final Clock clock;

    public DefaultInventoryService(StockRepository stock, StockMovementRepository movements,
                                   ReservationRepository reservations, StoreNetworkService stores,
                                   CatalogService catalog, DomainEventPublisher events,
                                   InventoryProperties properties, Clock clock) {
        this.stock = stock;
        this.movements = movements;
        this.reservations = reservations;
        this.stores = stores;
        this.catalog = catalog;
        this.events = events;
        this.fewLeftAt = properties.fewLeftAt();
        this.clock = clock;
    }

    @Override
    @Transactional
    public Result<StockLevel, ReceiveStockFailure> receiveStock(ReceiveStockCommand command) {
        if (stores.findDarkStore(command.storeId()).isEmpty()) {
            return Result.failure(new ReceiveStockFailure.UnknownStore(command.storeId()));
        }
        if (catalog.findProduct(command.productId()).isEmpty()) {
            return Result.failure(new ReceiveStockFailure.UnknownProduct(command.productId()));
        }
        UUID storeId = command.storeId().value();
        UUID productId = command.productId().value();
        Instant now = clock.instant();
        stock.receive(storeId, productId, command.quantity(), now);
        movements.save(StockMovement.received(storeId, productId, command.quantity(),
                command.recordedBy().value(), now));
        log.info("Received {} units of product {} at store {}, recorded by {}", command.quantity(), productId,
                storeId, command.recordedBy().value());
        events.publish(AuditRecorded.byAccount(command.recordedBy().value(), "stock.received",
                AuditTarget.of("store", storeId), Map.of("productId", productId.toString(),
                        "quantity", String.valueOf(command.quantity())), now));
        return Result.success(level(afterChange(storeId, productId, command.quantity(), now)));
    }

    @Override
    @Transactional
    public Result<StockLevel, WriteOffFailure> writeOffStock(WriteOffStockCommand command) {
        UUID storeId = command.storeId().value();
        UUID productId = command.productId().value();
        Instant now = clock.instant();
        if (stock.writeOff(storeId, productId, command.quantity(), now) == 0) {
            return Result.failure(new WriteOffFailure.NotEnoughStock(availableNow(storeId, productId)));
        }
        movements.save(StockMovement.writtenOff(storeId, productId, command.quantity(), command.reason(),
                command.recordedBy().value(), now));
        log.info("Wrote off {} units of product {} at store {} as {}, recorded by {}", command.quantity(), productId,
                storeId, command.reason(), command.recordedBy().value());
        events.publish(AuditRecorded.byAccount(command.recordedBy().value(), "stock.written-off",
                AuditTarget.of("store", storeId), Map.of("productId", productId.toString(),
                        "quantity", String.valueOf(command.quantity()), "reason", command.reason().name()), now));
        return Result.success(level(afterChange(storeId, productId, -command.quantity(), now)));
    }

    @Override
    public Optional<StockLevel> findStockLevel(StoreId storeId, ProductId productId) {
        return stock.findByStoreIdAndProductId(storeId.value(), productId.value()).map(DefaultInventoryService::level);
    }

    @Override
    public StockMovementPage listMovements(StoreId storeId, ProductId productId, Paging paging) {
        Slice<StockMovement> slice = movements.findByStoreIdAndProductIdOrderByCreatedAtDescIdDesc(storeId.value(),
                productId.value(), PageRequest.of(paging.page(), paging.size()));
        return new StockMovementPage(slice.getContent().stream().map(DefaultInventoryService::details).toList(),
                paging.page(), paging.size(), slice.hasNext());
    }

    private static StockMovementDetails details(StockMovement movement) {
        return new StockMovementDetails(movement.getId(), movement.getKind(), movement.getQuantity(),
                movement.getWriteOffReason(),
                movement.getReservationId() == null ? null : new ReservationId(movement.getReservationId()),
                movement.getRecordedBy() == null ? null : new AccountId(movement.getRecordedBy()),
                movement.getCreatedAt());
    }

    @Override
    public List<ProductAvailability> checkAvailability(StoreId storeId, Collection<ProductId> productIds) {
        List<ProductId> asked = List.copyOf(new LinkedHashSet<>(productIds));
        Map<UUID, Stock> found = stock.findByStoreIdAndProductIdIn(storeId.value(),
                        asked.stream().map(ProductId::value).toList()).stream()
                .collect(Collectors.toMap(Stock::getProductId, Function.identity()));
        return asked.stream()
                .map(productId -> new ProductAvailability(productId, availability(found.get(productId.value()))))
                .toList();
    }

    @Override
    public List<InStockChanged> currentStockOf(Collection<ProductId> productIds) {
        if (productIds.isEmpty()) {
            return List.of();
        }
        Instant now = clock.instant();
        return stock.findByProductIdInOrderByProductIdAscStoreIdAsc(
                        productIds.stream().map(ProductId::value).distinct().toList()).stream()
                .map(row -> InStockChanged.of(row.getStoreId(), row.getProductId(), row.available() > 0,
                        row.getVersion(), now))
                .toList();
    }

    /**
     * Tries every item, even after one fails, so that the answer lists every item the store has too few of. If any
     * item fails, the transaction is rolled back and the items that did succeed are not held either.
     */
    @Override
    @Transactional
    public Result<ReservationDetails, ReserveStockFailure> reserveStock(ReserveStockCommand command) {
        UUID storeId = command.storeId().value();
        Instant now = clock.instant();
        Map<ProductId, ReserveStockFailure.Shortage> shortages = new TreeMap<>(
                Comparator.comparing(ProductId::value));
        command.items().stream().sorted(BY_PRODUCT).forEach(item -> {
            UUID productId = item.productId().value();
            if (stock.reserve(storeId, productId, item.quantity(), now) == 0) {
                shortages.put(item.productId(), new ReserveStockFailure.Shortage(item.productId(), item.quantity(),
                        availableNow(storeId, productId)));
            } else {
                afterChange(storeId, productId, -item.quantity(), now);
            }
        });
        if (!shortages.isEmpty()) {
            TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
            List<ReserveStockFailure.Shortage> inAskedOrder = command.items().stream()
                    .map(item -> shortages.get(item.productId()))
                    .filter(Objects::nonNull)
                    .toList();
            return Result.failure(new ReserveStockFailure.NotEnoughStock(inAskedOrder));
        }
        Reservation reservation = Reservation.hold(storeId, command.items().stream()
                .map(item -> new ReservedItem(item.productId().value(), item.quantity()))
                .toList(), now, command.holdFor());
        reservations.save(reservation);
        recordMovements(MovementKind.RESERVED, List.of(reservation), now);
        log.info("Reserved {} items at store {} as reservation {}", reservation.getItems().size(), storeId,
                reservation.getId());
        return Result.success(details(reservation));
    }

    @Override
    @Transactional
    public Result<ReservationDetails, ReservationFailure> holdUntilPicked(ReservationId id) {
        Instant now = clock.instant();
        if (reservations.holdUntilEnded(id.value(), now) == 0) {
            return Result.failure(whyNotEnded(id, now));
        }
        Reservation reservation = reservations.findById(id.value()).orElseThrow();
        log.info("Reservation {} is held until picked", reservation.getId());
        return Result.success(details(reservation));
    }

    @Override
    @Transactional
    public Result<ReservationDetails, ReservationFailure> markPicked(ReservationId id) {
        Instant now = clock.instant();
        if (reservations.endWhileHeld(id.value(), ReservationStatus.PICKED, now) == 0) {
            return Result.failure(whyNotEnded(id, now));
        }
        Reservation reservation = reservations.findById(id.value()).orElseThrow();
        forEachInLockOrder(List.of(reservation), (storeId, productId, quantity) ->
                requireChanged(stock.pick(storeId, productId, quantity, now), "pick", storeId, productId));
        recordMovements(MovementKind.PICKED, List.of(reservation), now);
        log.info("Reservation {} was picked", reservation.getId());
        return Result.success(details(reservation));
    }

    @Override
    @Transactional
    public Result<ReservationDetails, ReservationFailure> releaseReservation(ReservationId id) {
        Instant now = clock.instant();
        if (reservations.end(id.value(), ReservationStatus.RELEASED, now) == 0) {
            return Result.failure(whyNotEnded(id, now));
        }
        Reservation reservation = reservations.findById(id.value()).orElseThrow();
        giveBack(List.of(reservation), now);
        recordMovements(MovementKind.RELEASED, List.of(reservation), now);
        log.info("Reservation {} was released", reservation.getId());
        return Result.success(details(reservation));
    }

    @Override
    public Optional<ReservationDetails> findReservation(ReservationId id) {
        return reservations.findById(id.value()).map(DefaultInventoryService::details);
    }

    /** Deletes up to {@code limit} reservations that ended before the cutoff; see ReservationRepository. */
    @Transactional
    public int deleteEndedBefore(Instant cutoff, int limit) {
        return reservations.deleteEndedBefore(cutoff, limit);
    }

    /**
     * Ends up to {@code limit} reservations whose hold ran out and gives their units back, in one transaction.
     * Reservations another instance is working on are skipped. Returns how many were ended.
     */
    @Transactional
    public int expireRunOut(int limit) {
        Instant now = clock.instant();
        List<UUID> ids = reservations.lockRunOut(now, limit);
        if (ids.isEmpty()) {
            return 0;
        }
        if (reservations.endAll(ids, ReservationStatus.EXPIRED, now) != ids.size()) {
            throw new IllegalStateException("A locked reservation was no longer active");
        }
        List<Reservation> expired = reservations.findAllById(ids);
        giveBack(expired, now);
        recordMovements(MovementKind.EXPIRED, expired, now);
        return expired.size();
    }

    private ReservationFailure whyNotEnded(ReservationId id, Instant now) {
        Optional<Reservation> reservation = reservations.findById(id.value());
        if (reservation.isEmpty()) {
            return new ReservationFailure.NotFound(id);
        }
        if (!reservation.get().isActive()) {
            return new ReservationFailure.AlreadyEnded(id, reservation.get().getStatus());
        }
        return new ReservationFailure.HoldRanOut(id);
    }

    private void giveBack(List<Reservation> ended, Instant now) {
        forEachInLockOrder(ended, (storeId, productId, quantity) -> {
            requireChanged(stock.release(storeId, productId, quantity, now), "release", storeId, productId);
            afterChange(storeId, productId, quantity, now);
        });
    }

    /**
     * Reads the row a statement just changed and publishes InStockChanged if the change, which moved the available
     * units by availableChange, took them to zero or up from zero. The statement holds the row's lock until commit,
     * so no other change can come between the statement and this read.
     */
    private Stock afterChange(UUID storeId, UUID productId, int availableChange, Instant now) {
        Stock row = stock.findByStoreIdAndProductId(storeId, productId).orElseThrow();
        boolean inStockNow = row.available() > 0;
        boolean inStockBefore = row.available() - availableChange > 0;
        if (inStockNow != inStockBefore) {
            events.publish(InStockChanged.of(storeId, productId, inStockNow, row.getVersion(), now));
        }
        return row;
    }

    /** Adds up the units per store and product, so each row is changed once, in lock order. */
    private static void forEachInLockOrder(List<Reservation> ended, StockChange change) {
        Map<UUID, Map<UUID, Integer>> byStore = new TreeMap<>();
        for (Reservation reservation : ended) {
            Map<UUID, Integer> byProduct = byStore.computeIfAbsent(reservation.getStoreId(), store -> new TreeMap<>());
            for (ReservedItem item : reservation.getItems()) {
                byProduct.merge(item.getProductId(), item.getQuantity(), Integer::sum);
            }
        }
        byStore.forEach((storeId, byProduct) ->
                byProduct.forEach((productId, quantity) -> change.apply(storeId, productId, quantity)));
    }

    /** A held unit is always counted in reserved, so a guarded change here can only fail through a bug. */
    private static void requireChanged(int changedRows, String change, UUID storeId, UUID productId) {
        if (changedRows != 1) {
            throw new IllegalStateException("Could not " + change + " held units of product " + productId
                    + " at store " + storeId);
        }
    }

    private void recordMovements(MovementKind kind, List<Reservation> forReservations, Instant now) {
        List<StockMovement> recorded = new ArrayList<>();
        for (Reservation reservation : forReservations) {
            for (ReservedItem item : reservation.getItems()) {
                recorded.add(StockMovement.forReservation(kind, reservation, item, now));
            }
        }
        movements.saveAll(recorded);
    }

    private int availableNow(UUID storeId, UUID productId) {
        return stock.findByStoreIdAndProductId(storeId, productId).map(Stock::available).orElse(0);
    }

    private Availability availability(Stock row) {
        int available = row == null ? 0 : row.available();
        if (available <= 0) {
            return Availability.OUT_OF_STOCK;
        }
        return available <= fewLeftAt ? Availability.FEW_LEFT : Availability.IN_STOCK;
    }

    private static StockLevel level(Stock row) {
        return new StockLevel(new StoreId(row.getStoreId()), new ProductId(row.getProductId()), row.getOnHand(),
                row.getReserved(), row.available());
    }

    private static ReservationDetails details(Reservation reservation) {
        return new ReservationDetails(new ReservationId(reservation.getId()), new StoreId(reservation.getStoreId()),
                reservation.getItems().stream()
                        .map(item -> new ReservationItem(new ProductId(item.getProductId()), item.getQuantity()))
                        .toList(),
                reservation.getStatus(), reservation.getCreatedAt(), reservation.getExpiresAt(),
                reservation.getEndedAt());
    }

    @FunctionalInterface
    private interface StockChange {
        void apply(UUID storeId, UUID productId, int quantity);
    }
}