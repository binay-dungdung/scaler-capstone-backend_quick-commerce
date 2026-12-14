package com.binaydungdung.quickcommerce.storenetwork.services;

import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.identity.api.account.AccountService;
import com.binaydungdung.quickcommerce.identity.api.account.Role;
import com.binaydungdung.quickcommerce.shared.audit.AuditRecorded;
import com.binaydungdung.quickcommerce.shared.audit.AuditTarget;
import com.binaydungdung.quickcommerce.shared.domain.events.DomainEventPublisher;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;
import com.binaydungdung.quickcommerce.storenetwork.api.AssignOperatorFailure;
import com.binaydungdung.quickcommerce.storenetwork.api.DarkStoreDetails;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreAccessService;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreOperatorDetails;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreOperatorService;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreStaff;
import com.binaydungdung.quickcommerce.storenetwork.models.StoreOperator;
import com.binaydungdung.quickcommerce.storenetwork.repositories.DarkStoreRepository;
import com.binaydungdung.quickcommerce.storenetwork.repositories.StoreOperatorRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Assigning checks the account's role with the account row share locked, so the role cannot be taken away between the
 * check and the insert: taking it waits for this transaction and then deletes the new row with the others.
 */
@Service
@Transactional(readOnly = true)
public class DefaultStoreOperatorService implements StoreOperatorService {

    private static final Logger log = LoggerFactory.getLogger(DefaultStoreOperatorService.class);

    private final StoreOperatorRepository operators;
    private final DarkStoreRepository darkStores;
    private final StoreAccessService storeAccess;
    private final AccountService accountService;
    private final DomainEventPublisher events;
    private final Clock clock;

    public DefaultStoreOperatorService(StoreOperatorRepository operators, DarkStoreRepository darkStores,
                                       StoreAccessService storeAccess, AccountService accountService,
                                       DomainEventPublisher events, Clock clock) {
        this.operators = operators;
        this.darkStores = darkStores;
        this.storeAccess = storeAccess;
        this.accountService = accountService;
        this.events = events;
        this.clock = clock;
    }

    @Override
    @Transactional
    public Result<StoreOperatorDetails, AssignOperatorFailure> assignOperator(StoreId storeId, AccountId accountId,
                                                                              AccountId assignedBy) {
        if (!darkStores.existsById(storeId.value())) {
            return Result.failure(new AssignOperatorFailure.StoreNotFound(storeId));
        }
        if (!accountService.holdsRole(accountId, Role.STORE_OPERATOR)) {
            return Result.failure(new AssignOperatorFailure.NotAStoreOperator(accountId));
        }
        StoreOperator operator = StoreOperator.assign(storeId.value(), accountId.value(), assignedBy.value(),
                clock.instant());
        if (operators.insertIfAbsent(operator.getId(), operator.getStoreId(), operator.getAccountId(),
                operator.getAssignedBy(), operator.getAssignedAt()) == 1) {
            log.info("Account {} now runs store {}, assigned by {}", accountId.value(), storeId.value(),
                    assignedBy.value());
            events.publish(AuditRecorded.byAccount(assignedBy.value(), "store.operator-added",
                    AuditTarget.of("store", storeId.value()), Map.of("accountId", accountId.value().toString()),
                    operator.getAssignedAt()));
        }
        return Result.success(operators.findByStoreIdAndAccountId(storeId.value(), accountId.value())
                .map(DefaultStoreOperatorService::details)
                .orElseThrow());
    }

    @Override
    @Transactional
    public boolean removeOperator(StoreId storeId, AccountId accountId) {
        boolean removed = operators.deleteByStoreIdAndAccountId(storeId.value(), accountId.value()) == 1;
        if (removed) {
            log.info("Account {} no longer runs store {}", accountId.value(), storeId.value());
            events.publish(AuditRecorded.of("store.operator-removed", AuditTarget.of("store", storeId.value()),
                    Map.of("accountId", accountId.value().toString()), clock.instant()));
        }
        return removed;
    }

    @Override
    public List<StoreOperatorDetails> listOperators(StoreId storeId) {
        return operators.findByStoreIdOrderByAssignedAtAscIdAsc(storeId.value()).stream()
                .map(DefaultStoreOperatorService::details)
                .toList();
    }

    @Override
    public List<DarkStoreDetails> listStoresRunBy(AccountId accountId) {
        return operators.findStoreIdsByAccountId(accountId.value()).stream()
                .map(darkStores::findById)
                .flatMap(Optional::stream)
                .map(DefaultStoreNetworkService::details)
                .toList();
    }

    @Override
    public boolean runsStore(StoreStaff staff, StoreId storeId) {
        return storeAccess.runsStore(staff, storeId);
    }

    private static StoreOperatorDetails details(StoreOperator operator) {
        return new StoreOperatorDetails(new StoreId(operator.getStoreId()), new AccountId(operator.getAccountId()),
                new AccountId(operator.getAssignedBy()), operator.getAssignedAt());
    }
}
