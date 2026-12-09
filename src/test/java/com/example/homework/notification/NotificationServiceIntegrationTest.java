package com.example.homework.notification;

import com.example.homework.notification.domain.Dispatch;
import com.example.homework.notification.domain.DispatchStatus;
import com.example.homework.notification.service.NotificationService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = "spring.datasource.url=jdbc:h2:mem:${random.uuid};MODE=PostgreSQL;DB_CLOSE_ON_EXIT=FALSE")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
public class NotificationServiceIntegrationTest {

    @Autowired
    private NotificationService service;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    public void emailSuccessIsStoredAsSent() throws Exception {
        String payload = "Teavituse sisu\n".repeat(1024);
        Dispatch response = service.send("EMAIL", "buyer@example.com", payload);

        assertThat(response.status()).isEqualTo(DispatchStatus.SENT);
        assertThat(response.dispatchCount()).isEqualTo(1);
        assertThat(response.failureCount()).isZero();
        assertThat(service.getHistory()).extracting(Dispatch::payload).containsExactly(payload);
    }

    @Test
    public void blockedTargetFailsBeforeDispatchIsInserted() {
        RuntimeException failure = assertThrows(RuntimeException.class,
                () -> service.send("SMS", "blocked-user@example.com", "hello"));
        assertThat(failure).hasMessage("Business Rule Violation: User is blacklisted or rate-limited by DB policy.");

        assertThat(service.getHistory()).isEmpty();
    }

    @Test
    public void unsupportedTypeIsStoredAsUnknown() {
        Exception failure = assertThrows(Exception.class,
                () -> service.send("FAX", "ops@example.com", "hello"));
        assertThat(failure).hasMessage("Unsupported type: FAX");

        Dispatch latest = service.getLatestState();
        assertThat(latest.status()).isEqualTo(DispatchStatus.UNKNOWN);
        assertThat(latest.message()).isEqualTo("Unsupported type: FAX");
    }

    @Test
    public void threeFailuresOpenCircuitBreakerForNextAttempt() {
        for (int i = 0; i < 3; i++) {
            RuntimeException failure = assertThrows(RuntimeException.class,
                    () -> service.send("EMAIL", "error-user@example.com", "boom"));
            assertThat(failure).hasMessage("SMTP Timeout");
        }

        RuntimeException failure = assertThrows(RuntimeException.class,
                () -> service.send("SMS", "ok-user@example.com", "hello"));
        assertThat(failure).hasMessage("Circuit breaker OPEN via database state.");

        Dispatch latest = service.getLatestState();
        assertThat(latest.status()).isEqualTo(DispatchStatus.REJECTED);
        assertThat(latest.failureCount()).isEqualTo(3);
        assertThat(latest.dispatchCount()).isEqualTo(4);
    }

    @Test
    void successfulDeliveryResetsConsecutiveFailureCount() throws Exception {
        String failingTarget = "error-user@example.com";
        for (int attempt = 0; attempt < 2; attempt++) {
            RuntimeException failure = assertThrows(RuntimeException.class,
                    () -> service.send("EMAIL", failingTarget, "boom"));
            assertThat(failure).hasMessage("SMTP Timeout");
        }
        assertThat(service.getLatestState().failureCount()).isEqualTo(2);

        service.send("SMS", "ok-user@example.com", "hello");

        Dispatch sent = service.getLatestState();
        assertThat(sent.status()).isEqualTo(DispatchStatus.SENT);
        assertThat(sent.failureCount()).isZero();

        RuntimeException failure = assertThrows(RuntimeException.class,
                () -> service.send("EMAIL", failingTarget, "boom"));
        assertThat(failure).hasMessage("SMTP Timeout");

        Dispatch failed = service.getLatestState();
        assertThat(failed.status()).isEqualTo(DispatchStatus.FAILED);
        assertThat(failed.failureCount()).isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"SMS", "PUSH"})
    void supportedChannelStoresSuccessfulDispatch(String type) throws Exception {
        Dispatch response = service.send(type, "recipient", "hello");

        assertThat(response.status()).isEqualTo(DispatchStatus.SENT);
        assertThat(service.getHistory()).extracting(Dispatch::type).containsExactly(type);
    }

    @Test
    void fourthRecentAttemptForSameTargetIsRejectedWithoutInsertingDispatch() throws Exception {
        String target = "frequent-recipient";
        for (int attempt = 0; attempt < 3; attempt++) {
            assertThat(service.send("SMS", target, "hello").status()).isEqualTo(DispatchStatus.SENT);
        }

        RuntimeException failure = assertThrows(RuntimeException.class,
                () -> service.send("SMS", target, "hello"));
        assertThat(failure).hasMessage("Business Rule Violation: User is blacklisted or rate-limited by DB policy.");
        assertThat(service.getHistory()).hasSize(3);
        assertThat(service.send("SMS", "another-recipient", "hello").status()).isEqualTo(DispatchStatus.SENT);
    }

    @Test
    void attemptsOlderThanOneMinuteDoNotCountTowardsRateLimit() throws Exception {
        String target = "returning-recipient";
        for (int attempt = 0; attempt < 3; attempt++) {
            service.send("SMS", target, "hello");
        }
        int agedAttempts = jdbcTemplate.update(
                "update ntf_tx set crt = dateadd('second', -61, current_timestamp) where tgt = ?", target);
        assertThat(agedAttempts).isEqualTo(3);

        Dispatch response = service.send("SMS", target, "hello again");

        assertThat(response.status()).isEqualTo(DispatchStatus.SENT);
        assertThat(service.getHistory()).hasSize(4);
    }
}
