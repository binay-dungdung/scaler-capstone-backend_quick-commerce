package com.binaydungdung.quickcommerce.storenetwork.services;

import com.binaydungdung.quickcommerce.storenetwork.api.StoreAccessService;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreId;
import com.binaydungdung.quickcommerce.storenetwork.api.StoreStaff;
import com.binaydungdung.quickcommerce.storenetwork.repositories.StoreOperatorRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class DefaultStoreAccessService implements StoreAccessService {

    private final StoreOperatorRepository operators;

    public DefaultStoreAccessService(StoreOperatorRepository operators) {
        this.operators = operators;
    }

    @Override
    public boolean runsStore(StoreStaff staff, StoreId storeId) {
        return staff.platformAdmin()
                || operators.existsByStoreIdAndAccountId(storeId.value(), staff.accountId().value());
    }
}
