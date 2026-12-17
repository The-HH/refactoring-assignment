package com.example.homework.notification.persistence;

import com.example.homework.notification.config.DispatchProperties.CircuitBreakerSettings;
import static org.assertj.core.api.Assertions.assertThat;

import com.example.homework.notification.domain.DeliveryResult;

import java.time.Duration;
import java.time.Instant;

import org.junit.jupiter.api.Test;

class ChannelStateEntityTest {
    @Test
    void recoveryStartsAtExactDeadlineAndRestartsFromFailedProbeCompletion() {
        ChannelStateEntity state = new ChannelStateEntity();
        CircuitBreakerSettings policy = new CircuitBreakerSettings(1, Duration.ofSeconds(60));
        Instant completed = Instant.parse("2026-01-01T00:00:00.123456Z");
        state.record(DeliveryResult.CHANNEL_FAILURE, completed, policy);

        Instant deadline = completed.plusSeconds(60);
        assertThat(state.isOpenAt(deadline.minusNanos(1000))).isTrue();
        assertThat(state.isOpenAt(deadline)).isFalse();

        Instant probeCompleted = deadline.plusSeconds(2);
        state.record(DeliveryResult.UNKNOWN_FAILURE, probeCompleted, policy);
        assertThat(state.isOpenAt(deadline.plusSeconds(60))).isTrue();
        assertThat(state.isOpenAt(probeCompleted.plusSeconds(60))).isFalse();
    }
}
