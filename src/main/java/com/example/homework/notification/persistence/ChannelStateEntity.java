package com.example.homework.notification.persistence;

import com.example.homework.notification.config.DispatchProperties.CircuitBreakerSettings;
import com.example.homework.notification.domain.DeliveryResult;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Entity
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(name = "channel_state")
public class ChannelStateEntity {
    @Id
    @Column(length = 32)
    private String channel;
    private int failureCount;
    private Instant recoveryAt;

    public Instant recoveryAt() {
        return recoveryAt;
    }

    public boolean isOpenAt(Instant now) {
        return recoveryAt != null && now.isBefore(recoveryAt);
    }

    public void record(DeliveryResult result, Instant completedAt, CircuitBreakerSettings policy) {
        // Admission under the row lock has already ruled out an active pause.
        boolean recoveryProbe = recoveryAt != null;
        switch (result) {
            case SUCCESS, TARGET_FAILURE -> {
                failureCount = 0;
                recoveryAt = null;
            }
            case CHANNEL_FAILURE -> {
                failureCount++;
                if (recoveryProbe || failureCount >= policy.failureThreshold()) {
                    recoveryAt = completedAt.plus(policy.recoveryTime());
                }
            }
            case UNKNOWN_FAILURE -> {
                if (recoveryProbe) {
                    recoveryAt = completedAt.plus(policy.recoveryTime());
                }
            }
        }
    }
}
