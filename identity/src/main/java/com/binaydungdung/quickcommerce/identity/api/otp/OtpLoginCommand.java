package com.binaydungdung.quickcommerce.identity.api.otp;

import com.binaydungdung.quickcommerce.identity.api.login.ClientInfo;
import com.binaydungdung.quickcommerce.shared.domain.phone.MobileNumber;

/** displayName is only used, and then needed, when no account holds the number, to sign up. It may be null. */
public record OtpLoginCommand(MobileNumber mobileNumber, String code, String displayName, ClientInfo client) {
}
