package com.binaydungdung.quickcommerce.delivery.services;

import com.binaydungdung.quickcommerce.delivery.api.AddRiderFailure;
import com.binaydungdung.quickcommerce.delivery.api.EndShiftFailure;
import com.binaydungdung.quickcommerce.delivery.api.RiderDetails;
import com.binaydungdung.quickcommerce.delivery.api.RiderService;
import com.binaydungdung.quickcommerce.delivery.api.RiderStatus;
import com.binaydungdung.quickcommerce.delivery.models.Rider;
import com.binaydungdung.quickcommerce.delivery.repositories.RiderRepository;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.identity.api.account.AccountService;
import com.binaydungdung.quickcommerce.identity.api.account.Role;
import com.binaydungdung.quickcommerce.shared.audit.AuditRecorded;
import com.binaydungdung.quickcommerce.shared.audit.AuditTarget;
import com.binaydungdung.quickcommerce.shared.domain.events.DomainEventPublisher;
import com.binaydungdung.quickcommerce.shared.domain.geo.GeoPoint;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreNetworkService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Adding checks the account's role with the account row share locked, so the role cannot be taken away between the
 * check and the insert: taking it waits for this transaction and then deletes the new rider.
 *
 * <p>Wherever a rider row and a delivery row are both locked, the rider's is locked first, so two transactions wait
 * for each other instead of deadlocking. The rider assigner takes both with SKIP LOCKED and never waits.
 */
@Service
@Transactional(readOnly = true)
public class DefaultRiderService implements RiderService {

    private static final Logger log = LoggerFactory.getLogger(DefaultRiderService.class);

    private final RiderRepository riders;
    private final RiderAssigner riderAssigner;
    private final StoreNetworkService stores;
    private final AccountService accountService;
    private final DomainEventPublisher events;
    private final Clock clock;

    public DefaultRiderService(RiderRepository riders, RiderAssigner riderAssigner, StoreNetworkService stores,
                               AccountService accountService, DomainEventPublisher events, Clock clock) {
        this.riders = riders;
        this.riderAssigner = riderAssigner;
        this.stores = stores;
        this.accountService = accountService;
        this.events = events;
        this.clock = clock;
    }

    @Override
    @Transactional
    public Result<RiderDetails, AddRiderFailure> addRider(StoreId storeId, AccountId accountId, AccountId addedBy) {
        if (stores.findDarkStore(storeId).isEmpty()) {
            return Result.failure(new AddRiderFailure.StoreNotFound(storeId));
        }
        if (!accountService.holdsRole(accountId, Role.RIDER)) {
            return Result.failure(new AddRiderFailure.NotARider(accountId));
        }
        Instant now = clock.instant();
        if (riders.insertIfAbsent(accountId.value(), storeId.value(), addedBy.value(), now) == 1) {
            log.info("Account {} is now a rider at store {}, added by {}", accountId.value(), storeId.value(),
                    addedBy.value());
            events.publish(AuditRecorded.byAccount(addedBy.value(), "rider.added",
                    AuditTarget.of("account", accountId.value()), Map.of("storeId", storeId.value().toString()), now));
        }
        Rider rider = riders.findById(accountId.value()).orElseThrow();
        if (!rider.getStoreId().equals(storeId.value())) {
            return Result.failure(new AddRiderFailure.AtAnotherStore(accountId, new StoreId(rider.getStoreId())));
        }
        return Result.success(details(rider));
    }

    @Override
    @Transactional
    public boolean removeRider(StoreId storeId, AccountId accountId) {
        if (riders.deleteByStoreIdAndAccountId(storeId.value(), accountId.value()) == 0) {
            return false;
        }
        log.info("Account {} is no longer a rider at store {}", accountId.value(), storeId.value());
        events.publish(AuditRecorded.of("rider.removed", AuditTarget.of("account", accountId.value()),
                Map.of("storeId", storeId.value().toString()), clock.instant()));
        riderAssigner.giveBackOrder(accountId.value(), storeId.value());
        return true;
    }

    @Override
    public List<RiderDetails> listRiders(StoreId storeId) {
        return riders.findByStoreIdOrderByAddedAtAscAccountIdAsc(storeId.value()).stream()
                .map(DefaultRiderService::details)
                .toList();
    }

    @Override
    public Optional<RiderDetails> findRider(AccountId accountId) {
        return riders.findById(accountId.value()).map(DefaultRiderService::details);
    }

    @Override
    @Transactional
    public Optional<RiderDetails> startShift(AccountId accountId) {
        if (riders.changeStatus(accountId.value(), RiderStatus.OFF_DUTY, RiderStatus.AVAILABLE, clock.instant())
                == 1) {
            log.info("Rider {} started a shift", accountId.value());
            findRider(accountId).ifPresent(rider -> riderAssigner.assign(rider.storeId().value()));
        }
        return findRider(accountId);
    }

    @Override
    @Transactional
    public Result<RiderDetails, EndShiftFailure> endShift(AccountId accountId) {
        if (riders.changeStatus(accountId.value(), RiderStatus.AVAILABLE, RiderStatus.OFF_DUTY, clock.instant())
                == 1) {
            log.info("Rider {} ended a shift", accountId.value());
        }
        Optional<RiderDetails> rider = findRider(accountId);
        if (rider.isEmpty()) {
            return Result.failure(new EndShiftFailure.NotARider(accountId));
        }
        if (rider.get().status() == RiderStatus.ON_DELIVERY) {
            return Result.failure(new EndShiftFailure.OnDelivery(accountId));
        }
        return Result.success(rider.get());
    }

    @Override
    @Transactional
    public boolean recordLocation(AccountId accountId, GeoPoint location) {
        return recordLocation(accountId, location, clock.instant());
    }

    @Override
    @Transactional
    public boolean recordLocation(AccountId accountId, GeoPoint location, Instant at) {
        return riders.recordLocation(accountId.value(), location.latitude(), location.longitude(), at) == 1;
    }

    static RiderDetails details(Rider rider) {
        return new RiderDetails(new AccountId(rider.getAccountId()), new StoreId(rider.getStoreId()),
                rider.getStatus(), rider.getStatusChangedAt(), new AccountId(rider.getAddedBy()), rider.getAddedAt());
    }
}
