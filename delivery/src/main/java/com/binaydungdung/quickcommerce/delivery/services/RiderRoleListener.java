package com.binaydungdung.quickcommerce.delivery.services;

import com.binaydungdung.quickcommerce.delivery.models.Rider;
import com.binaydungdung.quickcommerce.delivery.repositories.RiderRepository;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.identity.api.account.Role;
import com.binaydungdung.quickcommerce.identity.api.account.RoleListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Takes an account that loses RIDER out of its store, in the identity module's transaction, so giving the role back
 * later does not quietly put it back in the old store. An order it was given and has not picked up goes to another
 * rider.
 */
@Component
public class RiderRoleListener implements RoleListener {

    private static final Logger log = LoggerFactory.getLogger(RiderRoleListener.class);

    private final RiderRepository riders;
    private final RiderAssigner riderAssigner;

    public RiderRoleListener(RiderRepository riders, RiderAssigner riderAssigner) {
        this.riders = riders;
        this.riderAssigner = riderAssigner;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void roleRevoked(AccountId accountId, Role role) {
        if (role != Role.RIDER) {
            return;
        }
        Rider rider = riders.findById(accountId.value()).orElse(null);
        if (rider != null && riders.deleteByStoreIdAndAccountId(rider.getStoreId(), accountId.value()) == 1) {
            log.info("Account {} lost RIDER, so it is no longer a rider at its store", accountId.value());
            riderAssigner.giveBackOrder(accountId.value(), rider.getStoreId());
        }
    }
}
