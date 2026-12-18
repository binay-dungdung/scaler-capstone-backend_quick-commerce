package com.binaydungdung.quickcommerce.identity;

import com.binaydungdung.quickcommerce.QuickCommerceApplication;
import com.binaydungdung.quickcommerce.support.ServerTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Runs the real embedded Tomcat, because X-Forwarded-For is read by Tomcat's RemoteIpValve, which MockMvc skips. The
 * test connects from 127.0.0.1, which application.yml trusts as a proxy.
 */
@SpringBootTest(classes = QuickCommerceApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ClientAddressApiTest extends ServerTestBase {

    @Autowired
    private TestRestTemplate http;
    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void clientAddressWhenNoProxyHeaderShouldBeConnectingAddress() throws Exception {
        register("binay+address-direct@example.com", null);

        assertThat(sessionIp("binay+address-direct@example.com")).isEqualTo("127.0.0.1");
    }

    @Test
    void clientAddressWhenBehindTrustedProxyShouldBeAddressProxyAdded() throws Exception {
        register("binay+address-proxied@example.com", "203.0.113.9");

        assertThat(sessionIp("binay+address-proxied@example.com")).isEqualTo("203.0.113.9");
    }

    @Test
    void clientAddressWhenClientAddsForwardedAddressesShouldIgnoreThem() throws Exception {
        register("binay+address-spoofed@example.com", "198.51.100.1, 203.0.113.10");

        assertThat(sessionIp("binay+address-spoofed@example.com")).isEqualTo("203.0.113.10");
    }

    /** The session is started by the confirm step, so only that request carries the proxy header. */
    private void register(String email, String forwardedFor) throws Exception {
        String token = registrationToken(email, "long-enough", "Binay");
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (forwardedFor != null) {
            headers.set("X-Forwarded-For", forwardedFor);
        }
        ResponseEntity<String> response = http.postForEntity("/api/v1/auth/register/confirm",
                new HttpEntity<>(confirmRegistrationJson(token), headers), String.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
    }

    private String sessionIp(String email) {
        return jdbc.queryForObject("""
                SELECT s.ip_address FROM identity.sessions s JOIN identity.accounts a ON a.id = s.account_id
                WHERE a.email = ?""", String.class, email);
    }
}