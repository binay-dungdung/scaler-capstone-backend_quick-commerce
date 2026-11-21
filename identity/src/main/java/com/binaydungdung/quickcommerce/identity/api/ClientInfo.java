package com.binaydungdung.quickcommerce.identity.api;

public record ClientInfo(String userAgent, String ipAddress) {

    public static ClientInfo unknown() {
        return new ClientInfo(null, null);
    }
}