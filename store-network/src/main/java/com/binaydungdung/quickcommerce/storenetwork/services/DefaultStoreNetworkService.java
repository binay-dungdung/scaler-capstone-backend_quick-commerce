package com.binaydungdung.quickcommerce.storenetwork.services;

import com.binaydungdung.quickcommerce.shared.audit.AuditRecorded;
import com.binaydungdung.quickcommerce.shared.audit.AuditTarget;
import com.binaydungdung.quickcommerce.shared.domain.events.DomainEventPublisher;
import com.binaydungdung.quickcommerce.shared.domain.geo.GeoPoint;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import com.binaydungdung.quickcommerce.storenetwork.api.AddDarkStoreCommand;
import com.binaydungdung.quickcommerce.storenetwork.api.DarkStoreDetails;
import com.binaydungdung.quickcommerce.storenetwork.api.ServiceabilityFailure;
import com.binaydungdung.quickcommerce.storenetwork.api.ServingStore;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreNetworkService;
import com.binaydungdung.quickcommerce.storenetwork.models.DarkStore;
import com.binaydungdung.quickcommerce.storenetwork.repositories.DarkStoreRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Finding the serving store reads only the active stores near the location, then keeps those whose service radius
 * covers it. When several cover it, the nearest open one serves, so a location on the edge of two areas gets the
 * faster delivery. Two stores at the same distance are ordered by id, so the answer does not change between calls.
 * When every covering store is closed, the answer names the one that opens first, so the app can say when ordering
 * starts again.
 */
@Service
@Transactional(readOnly = true)
public class DefaultStoreNetworkService implements StoreNetworkService {

    private static final Logger log = LoggerFactory.getLogger(DefaultStoreNetworkService.class);

    private final DarkStoreRepository darkStores;
    private final DomainEventPublisher events;
    private final Clock clock;

    public DefaultStoreNetworkService(DarkStoreRepository darkStores, DomainEventPublisher events, Clock clock) {
        this.darkStores = darkStores;
        this.events = events;
        this.clock = clock;
    }

    @Override
    @Transactional
    public DarkStoreDetails addDarkStore(AddDarkStoreCommand command) {
        DarkStore store = DarkStore.create(command.name(), command.address(), command.location(),
                command.serviceRadiusMeters(), command.timeZone(), command.openingHours(), clock.instant());
        darkStores.save(store);
        log.info("Added dark store {} with a service radius of {} m", store.getId(), store.getServiceRadiusMeters());
        events.publish(AuditRecorded.of("store.added", AuditTarget.of("store", store.getId()),
                Map.of("name", store.getName()), store.getCreatedAt()));
        return details(store);
    }

    @Override
    public Optional<DarkStoreDetails> findDarkStore(StoreId id) {
        return darkStores.findById(id.value()).map(DefaultStoreNetworkService::details);
    }

    @Override
    public Result<ServingStore, ServiceabilityFailure> findServingStore(GeoPoint location) {
        Instant now = clock.instant();
        List<DarkStore> covering = darkStores.findActiveNear(location, DarkStore.MAX_SERVICE_RADIUS_METERS).stream()
                .filter(store -> store.covers(location))
                .sorted(Comparator.<DarkStore>comparingDouble(store -> store.distanceTo(location))
                        .thenComparing(DarkStore::getId))
                .toList();
        if (covering.isEmpty()) {
            return Result.failure(new ServiceabilityFailure.NotServiceable());
        }
        Optional<DarkStore> open = covering.stream().filter(store -> store.isOpenAt(now)).findFirst();
        if (open.isPresent()) {
            DarkStore store = open.get();
            return Result.success(new ServingStore(new StoreId(store.getId()), store.getName(),
                    (int) Math.round(store.distanceTo(location))));
        }
        return Result.failure(firstToOpen(covering, now));
    }

    private static ServiceabilityFailure.StoreClosed firstToOpen(List<DarkStore> stores, Instant now) {
        DarkStore first = stores.get(0);
        Instant firstOpening = null;
        for (DarkStore store : stores) {
            Optional<Instant> opens = store.nextOpeningAfter(now);
            if (opens.isPresent() && (firstOpening == null || opens.get().isBefore(firstOpening))) {
                first = store;
                firstOpening = opens.get();
            }
        }
        return new ServiceabilityFailure.StoreClosed(new StoreId(first.getId()), first.getName(), firstOpening);
    }

    static DarkStoreDetails details(DarkStore store) {
        return new DarkStoreDetails(new StoreId(store.getId()), store.getName(), store.getAddress(),
                store.location(), store.getServiceRadiusMeters(), store.getTimeZone(), store.getStatus(),
                store.getOpeningHours(), store.getCreatedAt());
    }
}