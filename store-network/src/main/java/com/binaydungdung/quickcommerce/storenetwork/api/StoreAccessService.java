package com.binaydungdung.quickcommerce.storenetwork.api;

/**
 * Whether a member of staff may act for a store. It reads only the store operators table, so a server that runs a
 * store endpoint without the rest of the module, such as the tracking server with its live store orders, can check it.
 * {@link StoreOperatorService#runsStore} gives the same answer.
 */
public interface StoreAccessService {

    /** True for a platform admin, and for an operator assigned to the store. */
    boolean runsStore(StoreStaff staff, StoreId storeId);
}
