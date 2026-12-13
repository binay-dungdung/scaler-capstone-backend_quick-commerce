package com.binaydungdung.quickcommerce.notification.testing;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.utility.DockerImageName;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Mailpit, an SMTP server for tests that keeps every email it receives and shows them through an HTTP API. Each
 * container starts once per test run, the first time a test asks for it.
 */
public final class TestMailpit {

    public static final String USERNAME = "binay";
    public static final String PASSWORD = "mailpit-password";

    private static final DockerImageName IMAGE = DockerImageName.parse("axllent/mailpit:v1.27.11");
    private static final int SMTP_PORT = 1025;
    private static final int HTTP_PORT = 8025;

    private final GenericContainer<?> container;
    private final HttpClient http = HttpClient.newHttpClient();
    private final ObjectMapper json = new ObjectMapper();

    private TestMailpit(GenericContainer<?> container) {
        this.container = container;
        container.withExposedPorts(SMTP_PORT, HTTP_PORT).start();
    }

    /** Takes any email without a login. A test can make it answer the sender or the recipient with an error code. */
    public static TestMailpit open() {
        return Open.MAILPIT;
    }

    /** Takes email only after STARTTLS, with a self-signed certificate for localhost, and a login. */
    public static TestMailpit withLogin() {
        return WithLogin.MAILPIT;
    }

    public String host() {
        return container.getHost();
    }

    public int smtpPort() {
        return container.getMappedPort(SMTP_PORT);
    }

    public List<ReceivedEmail> emails() {
        List<ReceivedEmail> emails = new ArrayList<>();
        for (JsonNode summary : request("GET", "/api/v1/messages", null).path("messages")) {
            JsonNode email = request("GET", "/api/v1/message/" + summary.path("ID").asText(), null);
            List<String> to = new ArrayList<>();
            email.path("To").forEach(recipient -> to.add(recipient.path("Address").asText()));
            emails.add(new ReceivedEmail(email.path("From").path("Name").asText(),
                    email.path("From").path("Address").asText(), to, email.path("Subject").asText(),
                    email.path("Text").asText(), Instant.parse(email.path("Date").asText())));
        }
        return emails;
    }

    public void deleteAll() {
        request("DELETE", "/api/v1/messages", "{}");
    }

    public void answerRecipientsWith(int smtpCode) {
        answer("Recipient", smtpCode);
    }

    public void answerSenderWith(int smtpCode) {
        answer("Sender", smtpCode);
    }

    public void answerNormally() {
        request("PUT", "/api/v1/chaos", """
                {"Sender": {"ErrorCode": 451, "Probability": 0},
                 "Recipient": {"ErrorCode": 451, "Probability": 0},
                 "Authentication": {"ErrorCode": 535, "Probability": 0}}""");
    }

    private void answer(String command, int smtpCode) {
        request("PUT", "/api/v1/chaos", """
                {"%s": {"ErrorCode": %d, "Probability": 100}}""".formatted(command, smtpCode));
    }

    private JsonNode request(String method, String path, String body) {
        URI uri = URI.create("http://" + host() + ":" + container.getMappedPort(HTTP_PORT) + path);
        HttpRequest request = HttpRequest.newBuilder(uri)
                .header("Content-Type", "application/json")
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                        : HttpRequest.BodyPublishers.ofString(body))
                .build();
        try {
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                throw new IllegalStateException(method + " " + path + " answered " + response.statusCode());
            }
            return response.body().isBlank() || !response.body().startsWith("{")
                    ? json.createObjectNode()
                    : json.readTree(response.body());
        } catch (IOException e) {
            throw new IllegalStateException(method + " " + path + " failed", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(method + " " + path + " was interrupted", e);
        }
    }

    public record ReceivedEmail(String fromName, String fromAddress, List<String> to, String subject, String text,
                                Instant date) {
    }

    private static final class Open {

        private static final TestMailpit MAILPIT =
                new TestMailpit(new GenericContainer<>(IMAGE).withEnv("MP_ENABLE_CHAOS", "true"));
    }

    private static final class WithLogin {

        private static final TestMailpit MAILPIT = new TestMailpit(new GenericContainer<>(IMAGE)
                .withEnv("MP_SMTP_AUTH", USERNAME + ":" + PASSWORD)
                .withEnv("MP_SMTP_TLS_CERT", "sans:localhost")
                .withEnv("MP_SMTP_TLS_KEY", "sans:localhost")
                .withEnv("MP_SMTP_REQUIRE_STARTTLS", "true"));
    }
}