package com.binaydungdung.quickcommerce.identity.api.account;

import com.binaydungdung.quickcommerce.identity.api.login.SessionId;
import com.binaydungdung.quickcommerce.shared.domain.outcome.Result;

/**
 * Deletes an account on its owner's or a platform admin's request. The row stays with nothing in it that names the
 * person, every session and code ends, every staff role is taken away, and other modules remove what they keep through
 * {@link AccountDeletionListener}. Orders stay, without the delivery address, because sales records must be kept. The
 * email gets a last message saying so. Deleting an account that is already deleted changes nothing and succeeds.
 */
public interface AccountDeletionService {

    /** Needs the session the request came with to have started recently, so its owner has just proved who they are. */
    Result<AccountDetails, AccountDeletionFailure> deleteOwnAccount(AccountId accountId, SessionId sessionId);

    /** For a platform admin acting on a request that reached support. */
    Result<AccountDetails, AccountDeletionFailure> deleteAccount(AccountId accountId, AccountId deletedBy);
}
