package com.binaydungdung.quickcommerce.identity.api.registration;

import com.binaydungdung.quickcommerce.identity.api.login.ClientInfo;

public record RegisterAccountCommand(String email, String rawPassword, String displayName, ClientInfo client) {
}