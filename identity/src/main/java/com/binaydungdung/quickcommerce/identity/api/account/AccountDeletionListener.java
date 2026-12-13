package com.binaydungdung.quickcommerce.identity.api.account;

import java.util.Optional;

/**
 * Lets another module refuse an account's deletion and remove what it keeps about the account. Both calls run inside
 * the deleting transaction, after the account row is locked, so a listener's changes are saved with the deletion or
 * not at all. Every listener is asked first; only when none refuses is the account deleted and every listener told.
 * Ordering refuses while the customer has an open order and ends any open checkout; delivery refuses while a rider
 * has an order in hand. Roles are taken away before accountDeleted, through each {@link RoleListener}, so a module
 * that only cares about staff roles needs nothing more.
 */
public interface AccountDeletionListener {

    /**
     * Returns why the account cannot be deleted now, or empty. May change things, such as ending an open checkout;
     * those changes are undone when this or another listener refuses.
     */
    default Optional<AccountDeletionBlocker> checkDeletion(AccountId accountId) {
        return Optional.empty();
    }

    /** Removes or anonymises what this module keeps about the account. */
    void accountDeleted(AccountId accountId);
}
