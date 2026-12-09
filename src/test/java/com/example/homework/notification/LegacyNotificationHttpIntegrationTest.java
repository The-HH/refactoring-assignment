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
import org.springframework.test.annotation.DirtiesContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "server.address=127.0.0.1",
        "spring.datasource.url=jdbc:h2:mem:${random.uuid};MODE=PostgreSQL;DB_CLOSE_ON_EXIT=FALSE"
})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class LegacyNotificationHttpIntegrationTest {

    @LocalServerPort
    private int port;

    @Autowired
    private JsonMapper jsonMapper;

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
            HttpResponse<String> rejected = client.send(request("/send")
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString("""
                            {"type":"FAX","target":"buyer@example.com","payload":"hello"}
                            """))
                    .build(), HttpResponse.BodyHandlers.ofString());
            assertThat(rejected.statusCode()).isEqualTo(500);

            JsonNode history = requestJson(client, request("/history").GET().build());
            assertThat(history.size()).isEqualTo(1);
            assertThat(history.get(0).get("status").asString()).isEqualTo("U");
        }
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
