package com.binaydungdung.quickcommerce.identity.api.account;

/**
 * Told when a role is taken from an account. It is called inside the transaction that takes the role, after the
 * account row is locked, so a listener's own changes are saved with it or not at all. The store network drops the
 * stores a former store operator was running here.
 */
public interface RoleListener {

    void roleRevoked(AccountId accountId, Role role);
}
