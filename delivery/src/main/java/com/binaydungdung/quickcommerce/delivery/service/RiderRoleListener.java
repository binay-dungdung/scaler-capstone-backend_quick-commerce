package com.binaydungdung.quickcommerce.delivery.service;

import com.binaydungdung.quickcommerce.delivery.repository.RiderRepository;
import com.binaydungdung.quickcommerce.identity.api.AccountId;
import com.binaydungdung.quickcommerce.identity.api.Role;
import com.binaydungdung.quickcommerce.identity.api.RoleListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Takes an account that loses RIDER out of its store, in the identity module's transaction, so giving the role back
 * later does not quietly put it back in the old store.
 */
@Component
public class RiderRoleListener implements RoleListener {

    private static final Logger log = LoggerFactory.getLogger(RiderRoleListener.class);

    private final RiderRepository riders;

    public RiderRoleListener(RiderRepository riders) {
        this.riders = riders;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void roleRevoked(AccountId accountId, Role role) {
        if (role == Role.RIDER && riders.deleteByAccountId(accountId.value()) == 1) {
            log.info("Account {} lost RIDER, so it is no longer a rider at its store", accountId.value());
        }
    }
}
