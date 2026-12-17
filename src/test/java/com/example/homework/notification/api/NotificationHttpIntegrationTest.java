package com.example.homework.notification.api;

import com.example.homework.notification.persistence.NotificationTestData;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verifyNoInteractions;

import com.example.homework.notification.service.DispatchService;
import com.example.homework.notification.support.NotificationIntegrationTest;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatusCode;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

@ActiveProfiles({"test", "dispatch-scenarios"})
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "server.address=127.0.0.1",
        "notification.history.default-limit=7"
})
class NotificationHttpIntegrationTest extends NotificationIntegrationTest {

    @MockitoSpyBean
    private DispatchService service;

    @LocalServerPort
    private int port;

    @Autowired
    private JsonMapper jsonMapper;

    @Autowired
    private NotificationTestData testData;

    @Test
    void historyUsesConfiguredLimitAndLatestMatchesTheFirst() throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            assertThat(requestJson(client, request("").GET().build()).toString()).isEqualTo("[]");

            for (int i = 1; i <= 8; i++) {
                assertThat(send(client, """
                        {"channel":"PUSH","recipient":"recipient-%d","payload":"hello"}
                        """.formatted(i)).statusCode()).isEqualTo(201);
            }

            JsonNode history = requestJson(client, request("").GET().build());
            assertThat(history.size()).isEqualTo(7);
            for (int i = 0; i < history.size(); i++) {
                assertNoRemovedFields(history.get(i));
                if (i > 0) {
                    assertThat(history.get(i).get("id").asLong()).isLessThan(history.get(i - 1).get("id").asLong());
                }
                assertThat(history.get(i).get("recipient").asString()).isEqualTo("recipient-" + (8 - i));
            }
            assertThat(requestJson(client, request("?limit=1").GET().build()).get(0)).isEqualTo(history.get(0));

            JsonNode firstPage = requestJson(client, request("?limit=3").GET().build());
            long cursor = firstPage.get(2).get("id").asLong();
            JsonNode nextPage = requestJson(client, request("?limit=3&beforeId=" + cursor).GET().build());
            assertThat(firstPage).hasSize(3);
            assertThat(nextPage).hasSize(3);
            assertThat(nextPage.get(0).get("id").asLong()).isLessThan(cursor);
            assertThat(nextPage.get(1).get("id").asLong()).isLessThan(nextPage.get(0).get("id").asLong());
            assertThat(nextPage.get(2).get("id").asLong()).isLessThan(nextPage.get(1).get("id").asLong());
            assertThat(nextPage.get(0).get("recipient").asString()).isEqualTo("recipient-5");
            assertThat(nextPage.get(1).get("recipient").asString()).isEqualTo("recipient-4");
            assertThat(nextPage.get(2).get("recipient").asString()).isEqualTo("recipient-3");
            assertThat(List.of(nextPage.get(0).get("id").asLong(), nextPage.get(1).get("id").asLong(),
                    nextPage.get(2).get("id").asLong()))
                    .doesNotContain(firstPage.get(0).get("id").asLong(), firstPage.get(1).get("id").asLong(), cursor);
        }
    }

    @Test
    void sendPreservesPayloadAndTargetCaseAtLengthLimits() throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            String target = "MixedCase" + "x".repeat(246);
            String payload = " " + "y".repeat(3998) + " ";
            assertThat(send(client, """
                    {"channel":"PUSH","recipient":"  %s  ","payload":"%s"}
                    """.formatted(target, payload)).statusCode()).isEqualTo(201);
            JsonNode stored = requestJson(client, request("?limit=1").GET().build()).get(0);
            assertThat(stored.get("recipient").asString()).isEqualTo(target);
            assertThat(stored.get("payload").asString()).isEqualTo(payload);

            String unknownType = "Z".repeat(32);
            assertProblem(send(client, """
                    {"channel":"%s","recipient":"recipient","payload":"hello"}
                    """.formatted(unknownType)), 422, "UNSUPPORTED_CHANNEL");
            assertThat(requestJson(client, request("?limit=1").GET().build()).get(0)).isEqualTo(stored);
        }
    }

    @Test
    void sendPreservesWhitespaceInNonBlankPayload() throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            String payload = "  hello\tworld\n";
            ObjectNode body = jsonMapper.createObjectNode().put("channel", " sms ")
                    .put("recipient", "\u0000\u2003recipient ").put("payload", payload);
            assertThat(send(client, body.toString()).statusCode()).isEqualTo(201);
            JsonNode stored = requestJson(client, request("?limit=1").GET().build()).get(0);
            assertThat(stored.get("recipient").asString()).isEqualTo("\u2003recipient");
            assertThat(stored.get("payload").asString()).isEqualTo(payload);
        }
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"  ", "\t\n", "\u2003", "\u00A0", "\u0085"})
    void blankFieldsAreRejectedBeforeDispatch(String blank) throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            assertInvalidSend(client, blank, "recipient", "hello");
            assertThat(assertInvalidSend(client, "SMS", blank, "hello")).isEqualTo("Target is mandatory.");
            assertInvalidSend(client, "SMS", "recipient", blank);
            verifyNoInteractions(service);
        }
    }

    @Test
    void invalidSendRequestsNeverReachTheServiceOrCreateHistory() throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            assertProblem(send(client, "{"), 400, "INVALID_REQUEST");
            HttpRequest emptyRequest = request("")
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.noBody())
                    .build();
            assertProblem(client.send(emptyRequest, HttpResponse.BodyHandlers.ofString()), 400, "INVALID_REQUEST");
            HttpRequest noHeaders = request("").POST(HttpRequest.BodyPublishers.noBody()).build();
            assertProblem(client.send(noHeaders, HttpResponse.BodyHandlers.ofString()), 400, "INVALID_REQUEST");
            HttpResponse<String> empty = send(client, "{}");
            assertProblem(empty, 400, "INVALID_REQUEST");
            assertThat(jsonMapper.readTree(empty.body()).get("errors"))
                    .extracting(error -> error.get("field").asString())
                    .containsExactlyInAnyOrder("channel", "recipient", "payload");
            assertProblem(send(client, """
                    {"recipient":"recipient","payload":"hello"}
                    """), 400, "INVALID_REQUEST");
            assertThat(assertProblem(send(client, """
                    {"channel":"SMS","payload":"hello"}
                    """), 400, "INVALID_REQUEST")).isEqualTo("Target is mandatory.");
            assertProblem(send(client, """
                    {"channel":"SMS","recipient":"recipient"}
                    """), 400, "INVALID_REQUEST");
            assertInvalidSend(client, "SMS", "\u0000", "hello");
            assertInvalidSend(client, "SMS", "recipient", "x".repeat(4001));
            assertInvalidSend(client, "SMS", "x".repeat(256), "hello");
            assertInvalidSend(client, "x".repeat(33), "recipient", "hello");
            // Uppercasing expands ß to SS, exceeding the stored type limit.
            assertInvalidSend(client, "x".repeat(31) + "ß", "recipient", "hello");
            verifyNoInteractions(service);
            assertThat(requestJson(client, request("").GET().build()).size()).isZero();
        }
    }

    private String assertInvalidSend(HttpClient client, String type, String target, String payload) throws Exception {
        ObjectNode body = jsonMapper.createObjectNode().put("channel", type).put("recipient", target).put("payload", payload);
        return assertProblem(send(client, body.toString()), 400, "INVALID_REQUEST");
    }

    @Test
    void storedDispatchCannotBeRewritten() throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            HttpResponse<String> sent = send(client, """
                    {"channel":"EMAIL","recipient":"buyer@example.com","payload":"original"}
                    """);
            assertThat(sent.statusCode()).isEqualTo(201);
            JsonNode original = jsonMapper.readTree(sent.body());
            HttpRequest patch = request("/" + original.get("id").asLong())
                    .header("Content-Type", "application/json")
                    .method("PATCH", HttpRequest.BodyPublishers.ofString("{\"payload\":\"changed\"}"))
                    .build();
            assertProblem(client.send(patch, HttpResponse.BodyHandlers.ofString()), 405, "METHOD_NOT_ALLOWED");
            assertThat(requestJson(client, request("?limit=1").GET().build()).get(0)).isEqualTo(original);
            JsonNode history = requestJson(client, request("").GET().build());
            assertThat(history.size()).isOne();
            assertThat(history.get(0)).isEqualTo(original);
        }
    }

    @Test
    void blocklistRejectsExactRecipientUntilRemoved() throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            testData.blockRecipient("buyer@example.com");
            String body = """
                    {"channel":"EMAIL","recipient":" BUYER@Example.com ","payload":"hello"}
                    """;
            assertProblem(send(client, body), 403, "RECIPIENT_BLOCKED");
            assertThat(requestJson(client, request("").GET().build()).size()).isZero();
            assertThat(send(client, """
                    {"channel":"EMAIL","recipient":"other-buyer@example.com","payload":"hello"}
                    """).statusCode()).isEqualTo(201);

            testData.unblockRecipient("buyer@example.com");
            assertThat(send(client, body).statusCode()).isEqualTo(201);
        }
    }

    @Test
    void createdResourceCanBeReadByLocationAndHistory() throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            HttpResponse<String> response = send(client, """
                    {"channel":" email ","recipient":"buyer@example.com","payload":"hello"}
                    """);
            assertThat(response.statusCode()).isEqualTo(201);
            JsonNode sent = jsonMapper.readTree(response.body());
            String path = "/" + sent.get("id").asLong();
            assertThat(response.headers().firstValue("Location")).contains("/api/v1/dispatches" + path);
            assertThat(sent.get("channel").asString()).isEqualTo("EMAIL");
            assertThat(sent.get("recipient").asString()).isEqualTo("buyer@example.com");
            assertThat(sent.get("payload").asString()).isEqualTo("hello");
            assertThat(sent.get("status").asString()).isEqualTo("SENT");
            assertThat(sent.get("failureReason").isNull()).isTrue();
            for (String field : List.of("createdAt", "completedAt")) {
                assertThat(Instant.parse(sent.get(field).asString())).isEqualTo(testData.databaseTime());
            }
            assertThat(requestJson(client, request(path).GET().build())).isEqualTo(sent);
            assertNoRemovedFields(sent);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"FAX", "WHATSAPP"})
    void unknownAndDisabledChannelsLeaveHistoryAndRateLimitUntouched(String type) throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            String body = """
                    {"channel":"%s","recipient":"buyer","payload":"hello"}
                    """;
            for (int attempt = 0; attempt < 3; attempt++) {
                assertProblem(send(client, body.formatted(type)), 422, "UNSUPPORTED_CHANNEL");
            }
            assertThat(requestJson(client, request("").GET().build()).size()).isZero();
            assertThat(send(client, body.formatted("SMS")).statusCode()).isEqualTo(201);
            assertThat(requestJson(client, request("").GET().build()).size()).isOne();
        }
    }

    @Test
    void suppressedPairReturnsForbiddenWithoutRetryOrHistory() throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            String body = """
                    {"channel":"SLACK","recipient":"recipient","payload":"hello"}
                    """;
            assertProblem(send(client, body), 422, "TARGET_FAILURE");
            assertProblem(send(client, body), 422, "TARGET_FAILURE");
            HttpResponse<String> denied = send(client, body);
            assertProblem(denied, 403, "TARGET_SUPPRESSED");
            assertThat(denied.headers().firstValue("Retry-After")).isEmpty();
            assertThat(send(client, body.replace("SLACK", "EMAIL")).statusCode()).isEqualTo(201);
            assertThat(service.findRecentDispatches()).hasSize(3);
        }
    }

    @Test
    void fourthRecentAttemptReturnsRateLimitWithoutRecordingIt() throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            String body = """
                    {"channel":"SMS","recipient":"frequent-recipient","payload":"hello"}
                    """;
            for (int attempt = 0; attempt < 3; attempt++) {
                assertThat(send(client, body).statusCode()).isEqualTo(201);
            }
            HttpResponse<String> limited = send(client, body);
            assertProblem(limited, 429, "RATE_LIMITED");
            assertThat(limited.headers().firstValue("Retry-After")).contains("61");
            testData.advanceSeconds(60);
            HttpResponse<String> atCutoff = send(client, body);
            assertProblem(atCutoff, 429, "RATE_LIMITED");
            assertThat(atCutoff.headers().firstValue("Retry-After")).contains("1");
            testData.advanceSeconds(1);
            assertThat(send(client, body).statusCode()).isEqualTo(201);
            assertThat(send(client, """
                    {"channel":"SMS","recipient":"another-recipient","payload":"hello"}
                    """).statusCode()).isEqualTo(201);
            assertThat(requestJson(client, request("").GET().build()).size()).isEqualTo(5);
        }
    }

    @Test
    void deliveryFailuresAndOpenCircuitReturnDistinctErrorsAndRemainInHistory() throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            for (int attempt = 0; attempt < 3; attempt++) {
                HttpResponse<String> failed = send(client, """
                        {"channel":"EMAIL_FAILURE","recipient":"error-user@example.com","payload":"hello"}
                        """);
                assertProblem(failed, 502, "CHANNEL_FAILURE");
                long id = jsonMapper.readTree(failed.body()).get("dispatchId").asLong();
                JsonNode stored = requestJson(client, request("/" + id).GET().build());
                assertThat(stored.get("failureReason").asString()).isEqualTo("CHANNEL_FAILURE");
            }
            HttpResponse<String> rejected = send(client, """
                    {"channel":"EMAIL_FAILURE","recipient":"another-recipient","payload":"hello"}
                    """);
            assertProblem(rejected, 503, "CIRCUIT_OPEN");
            assertThat(rejected.headers().firstValue("Retry-After")).contains("60");
            JsonNode history = requestJson(client, request("").GET().build());
            assertThat(history.size()).isEqualTo(4);
            assertThat(history.get(0).get("status").asString()).isEqualTo("REJECTED");
            assertThat(history.get(1).get("status").asString()).isEqualTo("FAILED");
        }
    }

    @Test
    void invalidParametersMissingResourcesAndMediaTypesReturnProblems() throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            for (String path : List.of("?limit=0", "?limit=101", "?limit=x", "?limit=",
                    "?beforeId=0", "?beforeId=-1", "?beforeId=not-a-number", "/0", "/abc")) {
                assertProblem(client.send(request(path).GET().build(), HttpResponse.BodyHandlers.ofString()),
                        400, "INVALID_REQUEST");
            }
            assertProblem(client.send(request("/99").GET().build(), HttpResponse.BodyHandlers.ofString()),
                    404, "DISPATCH_NOT_FOUND");
            HttpRequest plain = request("").header("Content-Type", "text/plain")
                    .POST(HttpRequest.BodyPublishers.ofString("private")).build();
            assertThat(assertProblem(client.send(plain, HttpResponse.BodyHandlers.ofString()), 415, "UNSUPPORTED_MEDIA_TYPE"))
                    .isEqualTo("Send the request as application/json.");
        }
    }

    @Test
    void frameworkHttpErrorsKeepTheirStatusWithoutExposingTheReason() throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            for (int status : new int[]{406, 413, 503, 504}) {
                doThrow(new ResponseStatusException(HttpStatusCode.valueOf(status), "private reason"))
                        .when(service).findDispatch(status);
                var response = client.send(request("/" + status).GET().build(), HttpResponse.BodyHandlers.ofString());
                String code = switch (status) {
                    case 406 -> "NOT_ACCEPTABLE";
                    case 413 -> "INVALID_REQUEST";
                    case 503 -> "SERVICE_UNAVAILABLE";
                    default -> "INTERNAL_ERROR";
                };
                assertProblem(response, status, code);
                assertThat(response.body()).doesNotContain("private reason");
            }
        }
    }

    @Test
    void internalAndConnectionErrorsDoNotExposeDiagnostics() throws Exception {
        try (HttpClient client = HttpClient.newHttpClient()) {
            doThrow(new IllegalStateException("private SQL"))
                    .doThrow(new CannotGetJdbcConnectionException("private SQL"))
                    .when(service).findDispatch(42);
            for (int status : new int[]{500, 503}) {
                HttpResponse<String> response = client.send(request("/42").GET().build(),
                        HttpResponse.BodyHandlers.ofString());
                assertProblem(response, status, status == 500 ? "INTERNAL_ERROR" : "SERVICE_UNAVAILABLE");
                assertThat(response.body()).doesNotContain("private", "SQL", "Exception", "dispatchId");
            }
        }
    }

    private HttpResponse<String> send(HttpClient client, String body) throws IOException, InterruptedException {
        return client.send(request("")
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build(), HttpResponse.BodyHandlers.ofString());
    }

    private String assertProblem(HttpResponse<String> response, int status, String code) {
        assertThat(response.statusCode()).isEqualTo(status);
        assertThat(response.headers().firstValue("Content-Type").orElse("")).startsWith("application/problem+json");
        JsonNode problem = jsonMapper.readTree(response.body());
        assertThat(problem.get("status").asInt()).isEqualTo(status);
        assertThat(problem.get("code").asString()).isEqualTo(code);
        assertThat(problem.get("title").asString()).isNotBlank();
        assertThat(problem.get("type").asString()).startsWith("urn:problem:notification:");
        assertThat(problem.get("instance").asString()).startsWith("urn:uuid:");
        if (status < 500 && !code.equals("TARGET_FAILURE")) {
            assertThat(problem.has("dispatchId")).isFalse();
        }
        if (problem.has("errors") || status == 415) {
            String detail = problem.get("detail").asString();
            assertThat(detail).isNotBlank();
            return detail;
        }
        assertThat(problem.has("detail")).isFalse();
        return null;
    }

    private HttpRequest.Builder request(String path) {
        URI uri = URI.create("http://127.0.0.1:" + port + "/api/v1/dispatches" + path);
        return HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(10));
    }

    private JsonNode requestJson(HttpClient client, HttpRequest request) throws IOException, InterruptedException {
        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as("HTTP status for %s", request.uri()).isEqualTo(200);
        assertThat(response.headers().firstValue("Content-Type").orElse("")).startsWith("application/json");
        return jsonMapper.readTree(response.body());
    }

    private static void assertNoRemovedFields(JsonNode dispatch) {
        assertThat(dispatch.propertyNames()).doesNotContain("type", "target", "blocked", "message", "errorDetail");
        assertThat(dispatch.has("updatedAt")).isFalse();
        assertThat(dispatch.has("dispatchCount")).isFalse();
        assertThat(dispatch.has("failureCount")).isFalse();
    }
}
