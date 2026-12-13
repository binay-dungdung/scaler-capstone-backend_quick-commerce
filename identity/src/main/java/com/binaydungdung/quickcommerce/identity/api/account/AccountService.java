package com.binaydungdung.quickcommerce.identity.api.account;

import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;

import java.util.List;
import java.util.Optional;

/**
 * Reading accounts, and the roles platform admins give and take. Roles travel in the access token, so a role given
 * shows in the next token, at the latest when the app refreshes. A role taken away ends every session of the account
 * at once, because its access tokens would still carry the role until they expire.
 */
public interface AccountService {

    Optional<AccountDetails> findAccount(AccountId accountId);

    Optional<AccountDetails> findAccountByEmail(String email);

    /** Giving a role the account already has changes nothing and adds no history row. */
    Result<AccountDetails, RoleChangeFailure> grantRole(ChangeRoleCommand command);

    /**
     * Taking a role the account does not have changes nothing. Otherwise every session of the account ends and every
     * {@link RoleListener} is told, in the same transaction.
     */
    Result<AccountDetails, RoleChangeFailure> revokeRole(ChangeRoleCommand command);

    /** The account's role history, newest first, at most {@code limit} rows. */
    List<RoleChangeDetails> listRoleChanges(AccountId accountId, int limit);

    /**
     * True if the account has the role now. Must run inside the caller's transaction: the account row stays share
     * locked until it ends, so the role cannot be taken away before the caller's own change is saved.
     */
    boolean holdsRole(AccountId accountId, Role role);
}
