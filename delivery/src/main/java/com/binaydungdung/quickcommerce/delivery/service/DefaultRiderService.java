package com.binaydungdung.quickcommerce.delivery.service;

import com.binaydungdung.quickcommerce.delivery.api.AddRiderFailure;
import com.binaydungdung.quickcommerce.delivery.api.RiderDetails;
import com.binaydungdung.quickcommerce.delivery.api.RiderService;
import com.binaydungdung.quickcommerce.delivery.api.RiderStatus;
import com.binaydungdung.quickcommerce.delivery.domain.Rider;
import com.binaydungdung.quickcommerce.delivery.repository.RiderRepository;
import com.binaydungdung.quickcommerce.identity.api.AccountId;
import com.binaydungdung.quickcommerce.identity.api.AccountService;
import com.binaydungdung.quickcommerce.identity.api.Role;
import com.binaydungdung.quickcommerce.shareddomain.outcome.Result;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreNetworkService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;
import java.util.Optional;

/**
 * Adding checks the account's role with the account row share locked, so the role cannot be taken away between the
 * check and the insert: taking it waits for this transaction and then deletes the new rider.
 */
@Service
@Transactional(readOnly = true)
public class DefaultRiderService implements RiderService {

    private static final Logger log = LoggerFactory.getLogger(DefaultRiderService.class);

    private final RiderRepository riders;
    private final StoreNetworkService stores;
    private final AccountService accountService;
    private final Clock clock;

    public DefaultRiderService(RiderRepository riders, StoreNetworkService stores, AccountService accountService,
                               Clock clock) {
        this.riders = riders;
        this.stores = stores;
        this.accountService = accountService;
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
        if (riders.insertIfAbsent(accountId.value(), storeId.value(), addedBy.value(), clock.instant()) == 1) {
            log.info("Account {} is now a rider at store {}, added by {}", accountId.value(), storeId.value(),
                    addedBy.value());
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
        boolean removed = riders.deleteByStoreIdAndAccountId(storeId.value(), accountId.value()) == 1;
        if (removed) {
            log.info("Account {} is no longer a rider at store {}", accountId.value(), storeId.value());
        }
        return removed;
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
        return moveTo(accountId, RiderStatus.AVAILABLE);
    }

    @Override
    @Transactional
    public Optional<RiderDetails> endShift(AccountId accountId) {
        return moveTo(accountId, RiderStatus.OFF_DUTY);
    }

    private Optional<RiderDetails> moveTo(AccountId accountId, RiderStatus status) {
        if (riders.changeStatus(accountId.value(), status, clock.instant()) == 1) {
            log.info("Rider {} is now {}", accountId.value(), status);
        }
        return findRider(accountId);
    }

    static RiderDetails details(Rider rider) {
        return new RiderDetails(new AccountId(rider.getAccountId()), new StoreId(rider.getStoreId()),
                rider.getStatus(), rider.getStatusChangedAt(), new AccountId(rider.getAddedBy()), rider.getAddedAt());
    }
}
