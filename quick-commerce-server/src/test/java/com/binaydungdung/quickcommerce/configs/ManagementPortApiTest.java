package com.binaydungdung.quickcommerce.configs;

import com.binaydungdung.quickcommerce.QuickCommerceApplication;
import com.binaydungdung.quickcommerce.support.ServerTestBase;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.TestPropertySource;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Actuator on its own port, as in application.yml: the real embedded Tomcat, with the API and management ports both
 * picked at random. Prometheus scrapes the management port without a token, because only the internal network
 * reaches it.
 */
@SpringBootTest(classes = QuickCommerceApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = "management.server.port=0")
class ManagementPortApiTest extends ServerTestBase {

    @LocalServerPort
    private int apiPort;
    @LocalManagementPort
    private int managementPort;

    private final RestClient http = RestClient.builder()
            .defaultStatusHandler(status -> true, (request, response) -> { })
            .build();

    @Test
    void prometheusOnManagementPortShouldBeOpenAndTaggedWithApplication() {
        http.get().uri("http://localhost:" + apiPort + "/api/v1/stores/serving?latitude=12.93&longitude=77.62")
                .retrieve().toBodilessEntity();

        ResponseEntity<String> response = http.get()
                .uri("http://localhost:" + managementPort + "/actuator/prometheus")
                .retrieve().toEntity(String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody())
                .contains("http_server_requests_seconds_bucket{application=\"quick-commerce-server\"")
                .contains("ordering_orders_delivery_time_seconds_bucket")
                .contains("delivery_rider_wait_seconds_bucket")
                .contains("messaging_outbox_waiting");
    }

    @Test
    void healthOnManagementPortShouldBePublic() {
        ResponseEntity<String> response = http.get()
                .uri("http://localhost:" + managementPort + "/actuator/health")
                .retrieve().toEntity(String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).contains("\"status\":\"UP\"");
    }

    @Test
    void metricsOnManagementPortShouldStillNeedPlatformAdmin() {
        ResponseEntity<String> response = http.get()
                .uri("http://localhost:" + managementPort + "/actuator/metrics")
                .retrieve().toEntity(String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void actuatorOnApiPortShouldNotBeServed() {
        ResponseEntity<String> prometheus = http.get()
                .uri("http://localhost:" + apiPort + "/actuator/prometheus")
                .retrieve().toEntity(String.class);
        ResponseEntity<String> health = http.get()
                .uri("http://localhost:" + apiPort + "/actuator/health")
                .retrieve().toEntity(String.class);

        assertThat(prometheus.getStatusCode()).isNotEqualTo(HttpStatus.OK);
        assertThat(health.getStatusCode()).isNotEqualTo(HttpStatus.OK);
    }
}
