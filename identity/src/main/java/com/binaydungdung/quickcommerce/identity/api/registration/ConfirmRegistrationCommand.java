package com.binaydungdung.quickcommerce.identity.api.registration;

import com.binaydungdung.quickcommerce.identity.api.login.ClientInfo;

public record ConfirmRegistrationCommand(String rawToken, ClientInfo client) {
}