package com.binaydungdung.quickcommerce.identity.api.mobilenumber;

import com.binaydungdung.quickcommerce.identity.api.account.AccountId;
import com.binaydungdung.quickcommerce.shared.domain.phone.MobileNumber;

public record VerifyMobileNumberCommand(AccountId accountId, MobileNumber mobileNumber, String code) {
}
