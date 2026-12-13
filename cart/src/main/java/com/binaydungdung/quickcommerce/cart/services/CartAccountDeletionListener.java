package com.binaydungdung.quickcommerce.cart.services;

import com.binaydungdung.quickcommerce.cart.repositories.CartRepository;
import com.binaydungdung.quickcommerce.identity.api.account.AccountDeletionListener;
import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Deletes a deleted account's cart, in the identity module's transaction. A cart never stops a deletion. */
@Component
public class CartAccountDeletionListener implements AccountDeletionListener {

    private final CartRepository carts;

    public CartAccountDeletionListener(CartRepository carts) {
        this.carts = carts;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void accountDeleted(AccountId accountId) {
        carts.deleteByAccountId(accountId.value());
    }
}
