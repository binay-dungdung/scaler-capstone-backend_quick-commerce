package com.binaydungdung.quickcommerce.identity.api.login;

public record ClientInfo(String userAgent, String ipAddress) {

    public static ClientInfo unknown() {
        return new ClientInfo(null, null);
    }
}