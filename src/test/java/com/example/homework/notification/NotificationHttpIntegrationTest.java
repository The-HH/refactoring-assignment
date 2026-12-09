package com.example.homework.notification;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "server.address=127.0.0.1",
        "spring.datasource.url=jdbc:h2:mem:${random.uuid};MODE=PostgreSQL;DB_CLOSE_ON_EXIT=FALSE"
})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class NotificationHttpIntegrationTest {

    @LocalServerPort
    private int port;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void updateReplacesStoredPayloadAndKeepsDispatchOutcome() throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            var response = send(client, """
                    {"type":"EMAIL","target":"buyer@example.com","payload":"original"}
                    """);
            assertThat(response.statusCode()).isEqualTo(200);
            JsonNode sent = jsonMapper.readTree(response.body());
            String path = "/" + sent.get("id").asLong();

            var update = request(path).header("Content-Type", "application/json")
                    .method("PATCH", HttpRequest.BodyPublishers.ofString("""
                            {"payload":"corrected"}
                            """)).build();
            JsonNode updated = requestJson(client, update);
            assertThat(updated.get("payload").asString()).isEqualTo("corrected");
            assertThat(updated.get("updatedAt").asLong()).isGreaterThanOrEqualTo(sent.get("updatedAt").asLong());
            for (String field : new String[]{"id", "type", "target", "status", "createdAt",
                    "failureCount", "dispatchCount", "blocked", "message"}) {
                assertThat(updated.get(field)).as(field).isEqualTo(sent.get(field));
            }
            assertThat(requestJson(client, request("/latest").GET().build())).isEqualTo(updated);
            JsonNode history = requestJson(client, request("/history").GET().build());
            assertThat(history.size()).isEqualTo(1);
            assertThat(history.get(0)).isEqualTo(updated);

            var missing = request("/999").header("Content-Type", "application/json")
                    .method("PATCH", update.bodyPublisher().orElseThrow()).build();
            assertError(client.send(missing, HttpResponse.BodyHandlers.ofString()),
                    404, "DISPATCH_NOT_FOUND", "/999");

            var invalid = request(path).header("Content-Type", "application/json")
                    .method("PATCH", HttpRequest.BodyPublishers.ofString("{}")).build();
            assertError(client.send(invalid, HttpResponse.BodyHandlers.ofString()), 400, "INVALID_REQUEST", path);
            assertThat(requestJson(client, request("/latest").GET().build())).isEqualTo(updated);
        }
    }

    @Test
    void updateCanClearFailedDispatchPayloadWithoutAffectingOpenCircuit() throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            for (int attempt = 0; attempt < 3; attempt++) {
                assertError(send(client, """
                        {"type":"EMAIL","target":"error-user@example.com","payload":"failed payload"}
                        """), 500, "DELIVERY_FAILED");
            }
            JsonNode failed = requestJson(client, request("/latest").GET().build());
            String path = "/" + failed.get("id").asLong();
            JsonNode updated = requestJson(client, request(path).header("Content-Type", "application/json")
                    .method("PATCH", HttpRequest.BodyPublishers.ofString("""
                            {"payload":""}
                            """)).build());

            assertThat(updated.get("payload").asString()).isEmpty();
            assertThat(updated.get("status").asString()).isEqualTo("E");
            assertThat(updated.get("failureCount").asInt()).isEqualTo(3);
            assertThat(updated.get("dispatchCount").asInt()).isEqualTo(3);
            assertThat(requestJson(client, request("/history").GET().build()).size()).isEqualTo(3);

            assertError(send(client, """
                    {"type":"SMS","target":"another-recipient"}
                    """), 500, "CIRCUIT_OPEN");
            JsonNode rejected = requestJson(client, request("/latest").GET().build());
            assertThat(rejected.get("status").asString()).isEqualTo("R");
            assertThat(rejected.get("failureCount").asInt()).isEqualTo(3);
            assertThat(rejected.get("dispatchCount").asInt()).isEqualTo(4);
        }
    }

    @Test
    void databaseBlocklistRejectsExactRecipientUntilRemoved() throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            jdbc.update("insert into blocked_recipient (target) values (?)", "buyer@example.com");
            String body = """
                    {"type":"EMAIL","target":" BUYER@Example.com "}
                    """;
            assertError(send(client, body), 500, "RECIPIENT_BLOCKED");
            assertThat(requestJson(client, request("/history").GET().build()).size()).isZero();
            assertThat(send(client, """
                    {"type":"EMAIL","target":"other-buyer@example.com"}
                    """).statusCode()).isEqualTo(200);

            jdbc.update("delete from blocked_recipient where target = ?", "buyer@example.com");
            assertThat(send(client, body).statusCode()).isEqualTo(200);
        }
    }

    @Test
    void sendPersistsNotificationExposedByHistoryAndLatestWithEpochMillisTimestamps() throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            long beforeSend = System.currentTimeMillis();
            JsonNode sent = requestJson(client, request("/send")
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("""
                            {"type":"EMAIL","target":"buyer@example.com","payload":"hello"}
                            """))
                    .build());
            long afterSend = System.currentTimeMillis();

            assertThat(sent.get("status").asString()).isEqualTo("S");
            assertThat(sent.get("type").asString()).isEqualTo("EMAIL");
            assertThat(sent.get("target").asString()).isEqualTo("buyer@example.com");
            assertThat(sent.get("payload").asString()).isEqualTo("hello");
            assertThat(sent.get("id").asLong()).isPositive();
            assertThat(sent.get("failureCount").asInt()).isZero();
            assertThat(sent.get("dispatchCount").asInt()).isEqualTo(1);
            assertThat(sent.get("blocked").asString()).isEqualTo("N");
            assertThat(sent.get("message").asString()).isEqualTo("SENT");
            for (String field : new String[]{"createdAt", "updatedAt"}) {
                JsonNode timestamp = sent.path(field);
                assertThat(timestamp.isIntegralNumber()).as(field).isTrue();
                assertThat(timestamp.asLong()).as(field).isBetween(beforeSend, afterSend);
            }

            JsonNode history = requestJson(client, request("/history").GET().build());
            assertThat(history.isArray()).isTrue();
            assertThat(history.size()).isEqualTo(1);
            assertThat(history.get(0)).isEqualTo(sent);
            assertThat(requestJson(client, request("/latest").GET().build())).isEqualTo(sent);
        }
    }

    @Test
    void unsupportedAttemptRemainsInHistoryAfterHttpError() throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            assertError(send(client, """
                    {"type":"FAX","target":"buyer@example.com","payload":"hello"}
                    """), 500, "UNSUPPORTED_TYPE");

            JsonNode history = requestJson(client, request("/history").GET().build());
            assertThat(history.size()).isEqualTo(1);
            assertThat(history.get(0).get("status").asString()).isEqualTo("U");
        }
    }

    @Test
    void invalidAndBlockedRequestsDoNotCreateHistory() throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            assertError(send(client, "{"), 400, "INVALID_REQUEST");
            assertError(send(client, """
                    {"type":"SMS","target":" "}
                    """), 400, "INVALID_REQUEST");
            assertError(send(client, """
                    {"type":"SMS","target":"\\u2003\\u00A0\\u0085"}
                    """), 400, "INVALID_REQUEST");
            assertError(send(client, """
                    {"type":"SMS","target":"%s"}
                    """.formatted("x".repeat(256))), 400, "INVALID_REQUEST");
            assertError(send(client, """
                    {"type":"SMS","target":"blocked-user"}
                    """), 500, "RECIPIENT_BLOCKED");
            assertThat(requestJson(client, request("/history").GET().build()).size()).isZero();
        }
    }

    @Test
    void fourthRecentAttemptReturnsRateLimitWithoutRecordingIt() throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            String body = """
                    {"type":"SMS","target":"frequent-recipient"}
                    """;
            for (int attempt = 0; attempt < 3; attempt++) {
                assertThat(send(client, body).statusCode()).isEqualTo(200);
            }
            assertError(send(client, body), 500, "RATE_LIMITED");
            assertThat(requestJson(client, request("/history").GET().build()).size()).isEqualTo(3);
        }
    }

    @Test
    void deliveryFailuresAndOpenCircuitReturnDistinctErrorsAndRemainInHistory() throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            for (int attempt = 0; attempt < 3; attempt++) {
                assertError(send(client, """
                        {"type":"EMAIL","target":"error-user@example.com"}
                        """), 500, "DELIVERY_FAILED");
            }
            assertError(send(client, """
                    {"type":"FAX","target":"another-recipient"}
                    """), 500, "CIRCUIT_OPEN");
            JsonNode history = requestJson(client, request("/history").GET().build());
            assertThat(history.size()).isEqualTo(4);
            assertThat(history.get(0).get("status").asString()).isEqualTo("R");
            assertThat(history.get(1).get("status").asString()).isEqualTo("E");
        }
    }

    private HttpResponse<String> send(HttpClient client, String body) throws IOException, InterruptedException {
        return client.send(request("/send")
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    private void assertError(HttpResponse<String> response, int status, String code) {
        assertError(response, status, code, "/send");
    }

    private void assertError(HttpResponse<String> response, int status, String code, String path) {
        assertThat(response.statusCode()).isEqualTo(status);
        assertThat(response.headers().firstValue("Content-Type").orElse("")).startsWith("application/json");
        JsonNode error = jsonMapper.readTree(response.body());
        assertThat(error.get("status").asInt()).isEqualTo(status);
        assertThat(error.get("code").asString()).isEqualTo(code);
        assertThat(error.get("message").asString()).isNotBlank();
        assertThat(error.get("path").asString()).isEqualTo("/api/legacy/notifications" + path);
    }

    private HttpRequest.Builder request(String path) {
        URI uri = URI.create("http://127.0.0.1:" + port + "/api/legacy/notifications" + path);
        return HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(10));
    }

    private JsonNode requestJson(HttpClient client, HttpRequest request) throws IOException, InterruptedException {
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as("HTTP status for %s", request.uri()).isEqualTo(200);
        assertThat(response.headers().firstValue("Content-Type").orElse("")).startsWith("application/json");
        return jsonMapper.readTree(response.body());
    }
}
