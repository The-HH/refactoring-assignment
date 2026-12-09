package com.example.homework.notification;

import com.example.homework.notification.domain.Dispatch;
import com.example.homework.notification.domain.DispatchStatus;
import com.example.homework.notification.service.DispatchException;
import com.example.homework.notification.service.DispatchException.Code;
import com.example.homework.notification.service.NotificationService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = "spring.datasource.url=jdbc:h2:mem:${random.uuid};MODE=PostgreSQL;DB_CLOSE_ON_EXIT=FALSE")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
public class NotificationServiceIntegrationTest {
    private static final AtomicReference<LocalDateTime> TEST_DATABASE_TIME = new AtomicReference<>();

    @Autowired
    private NotificationService service;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private AutowireCapableBeanFactory beanFactory;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Test
    void rateLimitUsesShiftedDatabaseClockAfterWaitingForLock() throws Exception {
        LocalDateTime initialTime = LocalDateTime.now().plusHours(4).withNano(0);
        TEST_DATABASE_TIME.set(initialTime);
        jdbcTemplate.execute("drop alias dispatch_clock");
        jdbcTemplate.execute("create alias dispatch_clock for '"
                + NotificationServiceIntegrationTest.class.getName() + ".testDatabaseTime()'");

        String target = "shared-recipient";
        for (int attempt = 0; attempt < 3; attempt++) {
            assertThat(service.send("SMS", target, "hello").createdAt().toLocalDateTime()).isEqualTo(initialTime);
        }

        LocalDateTime boundary = initialTime.plusMinutes(1);
        TEST_DATABASE_TIME.set(boundary);
        DispatchException rejection = assertThrows(DispatchException.class, () -> service.send("SMS", target, "hello"));
        assertThat(rejection.code()).isEqualTo(Code.RATE_LIMITED);

        LocalDateTime afterBoundary = boundary.plusNanos(1_000_000);
        NotificationService otherService = beanFactory.createBean(NotificationService.class);
        try (var executor = Executors.newSingleThreadExecutor()) {
            Future<Dispatch> waitingAttempt = new TransactionTemplate(transactionManager).execute(ignored -> {
                jdbcTemplate.queryForObject("select id from dispatch_state where id = 1 for update", Integer.class);
                Future<Dispatch> attempt = executor.submit(() -> otherService.send("SMS", target, "hello"));
                await().pollInSameThread().pollInterval(Duration.ofMillis(10)).atMost(Duration.ofSeconds(2))
                        .until(() -> jdbcTemplate.queryForObject("""
                                select count(*) from information_schema.sessions where blocker_id = session_id()
                                """, Integer.class) == 1);
                TEST_DATABASE_TIME.set(afterBoundary);
                return attempt;
            });
            Dispatch accepted = waitingAttempt.get(5, TimeUnit.SECONDS);
            assertThat(accepted.status()).isEqualTo(DispatchStatus.SENT);
            assertThat(accepted.createdAt().toLocalDateTime()).isEqualTo(afterBoundary);
            assertThat(accepted.updatedAt().toLocalDateTime()).isEqualTo(afterBoundary);
            assertThat(service.getHistory()).hasSize(4);
        }
    }

    public static LocalDateTime testDatabaseTime() {
        return TEST_DATABASE_TIME.get();
    }

    @Test
    void concurrentAttemptsAcrossServiceInstancesRespectRecipientLimit() throws Exception {
        NotificationService otherService = beanFactory.createBean(NotificationService.class);
        CountDownLatch ready = new CountDownLatch(4);
        CountDownLatch start = new CountDownLatch(1);

        try (var executor = Executors.newFixedThreadPool(4)) {
            var attempts = new ArrayList<Future<Boolean>>();
            for (NotificationService instance : List.of(service, otherService, service, otherService)) {
                attempts.add(executor.submit(() -> {
                    ready.countDown();
                    if (!start.await(5, TimeUnit.SECONDS)) {
                        throw new AssertionError("Concurrent dispatch did not start");
                    }
                    try {
                        return instance.send("SMS", "shared-recipient", "hello").status() == DispatchStatus.SENT;
                    } catch (DispatchException failure) {
                        assertThat(failure.code()).isEqualTo(Code.RATE_LIMITED);
                        return false;
                    }
                }));
            }

            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            var results = new ArrayList<Boolean>();
            for (Future<Boolean> attempt : attempts) {
                results.add(attempt.get(10, TimeUnit.SECONDS));
            }
            assertThat(results).containsExactlyInAnyOrder(true, true, true, false);
        }

        assertThat(service.getHistory()).extracting(Dispatch::dispatchCount).containsExactly(3, 2, 1);
    }

    @Test
    void failedInsertRollsBackDispatchAndFailureCounters() throws Exception {
        String invalidTarget = "error-write@example.com";
        jdbcTemplate.execute("alter table ntf_tx add check (tgt <> 'error-write@example.com')");
        assertThrows(DataIntegrityViolationException.class, () -> service.send("EMAIL", invalidTarget, "hello"));

        assertThat(service.getHistory()).isEmpty();
        assertThat(jdbcTemplate.queryForObject("select failure_count from dispatch_state where id = 1", Integer.class))
                .isZero();
        assertThat(service.send("SMS", "valid-recipient", "hello").dispatchCount()).isEqualTo(1);
    }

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
        DispatchException failure = assertThrows(DispatchException.class,
                () -> service.send("SMS", "blocked-user@example.com", "hello"));
        assertThat(failure.code()).isEqualTo(Code.RECIPIENT_BLOCKED);

        assertThat(service.getHistory()).isEmpty();
    }

    @Test
    public void unsupportedTypeIsStoredAsUnknown() {
        Exception failure = assertThrows(Exception.class,
                () -> service.send("FAX", "ops@example.com", "hello"));
        assertThat(failure).hasMessage("Unsupported type: FAX");

        Dispatch latest = service.findLatestDispatch();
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

        Dispatch latest = service.findLatestDispatch();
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
        assertThat(service.findLatestDispatch().failureCount()).isEqualTo(2);

        service.send("SMS", "ok-user@example.com", "hello");

        Dispatch sent = service.findLatestDispatch();
        assertThat(sent.status()).isEqualTo(DispatchStatus.SENT);
        assertThat(sent.failureCount()).isZero();

        RuntimeException failure = assertThrows(RuntimeException.class,
                () -> service.send("EMAIL", failingTarget, "boom"));
        assertThat(failure).hasMessage("SMTP Timeout");

        Dispatch failed = service.findLatestDispatch();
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

        DispatchException failure = assertThrows(DispatchException.class,
                () -> service.send("SMS", target, "hello"));
        assertThat(failure.code()).isEqualTo(Code.RATE_LIMITED);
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
