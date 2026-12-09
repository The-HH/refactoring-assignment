package com.example.homework.notification;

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
public class LegacyNotificationEngineIntegrationTest {

  @Autowired
  private LegacyNotificationEngine engine;

  @Autowired
  private JdbcTemplate jdbcTemplate;

  @Test
  public void emailSuccessIsStoredAsSent() throws Exception {
    String payload = "Teavituse sisu\n".repeat(1024);
    LegacyNotificationResponse response = engine.processNotification("EMAIL", "buyer@example.com", payload);

    assertThat(response.getStatus()).isEqualTo("S");
    assertThat(response.getDispatchCount()).isEqualTo(1);
    assertThat(response.getFailureCount()).isZero();
    assertThat(engine.getHistory()).extracting(LegacyNotificationResponse::getPayload).containsExactly(payload);
  }

  @Test
  public void blockedTargetFailsBeforeDispatchIsInserted() {
    RuntimeException failure = assertThrows(RuntimeException.class,
        () -> engine.processNotification("SMS", "blocked-user@example.com", "hello"));
    assertThat(failure).hasMessage("Business Rule Violation: User is blacklisted or rate-limited by DB policy.");

    assertThat(engine.getHistory()).isEmpty();
  }

  @Test
  public void unsupportedTypeIsStoredAsUnknown() {
    Exception failure = assertThrows(Exception.class,
        () -> engine.processNotification("FAX", "ops@example.com", "hello"));
    assertThat(failure).hasMessage("Unsupported type: FAX");

    LegacyNotificationResponse latest = engine.getLatestState();
    assertThat(latest.getStatus()).isEqualTo("U");
    assertThat(latest.getMessage()).isEqualTo("Unsupported type: FAX");
  }

  @Test
  public void threeFailuresOpenCircuitBreakerForNextAttempt() {
    for (int i = 0; i < 3; i++) {
      RuntimeException failure = assertThrows(RuntimeException.class,
          () -> engine.processNotification("EMAIL", "error-user@example.com", "boom"));
      assertThat(failure).hasMessage("SMTP Timeout");
    }

    RuntimeException failure = assertThrows(RuntimeException.class,
        () -> engine.processNotification("SMS", "ok-user@example.com", "hello"));
    assertThat(failure).hasMessage("Circuit breaker OPEN via database state.");

    LegacyNotificationResponse latest = engine.getLatestState();
    assertThat(latest.getStatus()).isEqualTo("R");
    assertThat(latest.getFailureCount()).isEqualTo(3);
    assertThat(latest.getDispatchCount()).isEqualTo(4);
  }

  @Test
  void successfulDeliveryResetsConsecutiveFailureCount() throws Exception {
    String failingTarget = "error-user@example.com";
    for (int attempt = 0; attempt < 2; attempt++) {
      RuntimeException failure = assertThrows(RuntimeException.class,
          () -> engine.processNotification("EMAIL", failingTarget, "boom"));
      assertThat(failure).hasMessage("SMTP Timeout");
    }
    assertThat(engine.getLatestState().getFailureCount()).isEqualTo(2);

    engine.processNotification("SMS", "ok-user@example.com", "hello");

    LegacyNotificationResponse sent = engine.getLatestState();
    assertThat(sent.getStatus()).isEqualTo("S");
    assertThat(sent.getFailureCount()).isZero();

    RuntimeException failure = assertThrows(RuntimeException.class,
        () -> engine.processNotification("EMAIL", failingTarget, "boom"));
    assertThat(failure).hasMessage("SMTP Timeout");

    LegacyNotificationResponse failed = engine.getLatestState();
    assertThat(failed.getStatus()).isEqualTo("E");
    assertThat(failed.getFailureCount()).isEqualTo(1);
  }

  @ParameterizedTest
  @ValueSource(strings = {"SMS", "PUSH"})
  void supportedChannelStoresSuccessfulDispatch(String type) throws Exception {
    LegacyNotificationResponse response = engine.processNotification(type, "recipient", "hello");

    assertThat(response.getStatus()).isEqualTo("S");
    assertThat(engine.getHistory()).extracting(LegacyNotificationResponse::getType).containsExactly(type);
  }

  @Test
  void fourthRecentAttemptForSameTargetIsRejectedWithoutInsertingDispatch() throws Exception {
    String target = "frequent-recipient";
    for (int attempt = 0; attempt < 3; attempt++) {
      assertThat(engine.processNotification("SMS", target, "hello").getStatus()).isEqualTo("S");
    }

    RuntimeException failure = assertThrows(RuntimeException.class,
        () -> engine.processNotification("SMS", target, "hello"));
    assertThat(failure).hasMessage("Business Rule Violation: User is blacklisted or rate-limited by DB policy.");
    assertThat(engine.getHistory()).hasSize(3);
    assertThat(engine.processNotification("SMS", "another-recipient", "hello").getStatus()).isEqualTo("S");
  }

  @Test
  void attemptsOlderThanOneMinuteDoNotCountTowardsRateLimit() throws Exception {
    String target = "returning-recipient";
    for (int attempt = 0; attempt < 3; attempt++) {
      engine.processNotification("SMS", target, "hello");
    }
    int agedAttempts = jdbcTemplate.update(
        "update ntf_tx set crt = dateadd('second', -61, current_timestamp) where tgt = ?", target);
    assertThat(agedAttempts).isEqualTo(3);

    LegacyNotificationResponse response = engine.processNotification("SMS", target, "hello again");

    assertThat(response.getStatus()).isEqualTo("S");
    assertThat(engine.getHistory()).hasSize(4);
  }
}
