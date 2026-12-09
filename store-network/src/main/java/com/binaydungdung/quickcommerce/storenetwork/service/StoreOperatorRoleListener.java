package com.binaydungdung.quickcommerce.storenetwork.service;

import com.binaydungdung.quickcommerce.identity.api.AccountId;
import com.binaydungdung.quickcommerce.identity.api.Role;
import com.binaydungdung.quickcommerce.identity.api.RoleListener;
import com.binaydungdung.quickcommerce.storenetwork.repository.StoreOperatorRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Takes every store from an account that loses STORE_OPERATOR, in the identity module's transaction, so giving the
 * role back later does not quietly give back the old stores.
 */
@Component
public class StoreOperatorRoleListener implements RoleListener {

    private static final Logger log = LoggerFactory.getLogger(StoreOperatorRoleListener.class);

    private final StoreOperatorRepository operators;

    public StoreOperatorRoleListener(StoreOperatorRepository operators) {
        this.operators = operators;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void roleRevoked(AccountId accountId, Role role) {
        if (role != Role.STORE_OPERATOR) {
            return;
        }
        int removed = operators.deleteByAccountId(accountId.value());
        if (removed > 0) {
            log.info("Account {} lost STORE_OPERATOR, so it no longer runs {} stores", accountId.value(), removed);
        }
    }
}
