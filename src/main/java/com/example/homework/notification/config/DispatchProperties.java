package com.example.homework.notification.config;

import com.example.homework.notification.domain.DeliveryResult;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.time.Duration;
import java.util.Map;

@Validated
@ConfigurationProperties("notification")
public record DispatchProperties(
        @NotNull @Valid RateLimitSettings rateLimit,
        @NotNull @Valid HistorySettings history,
        @NotEmpty Map<String, @NotNull @Valid ChannelSettings> channels
) {
    public record RateLimitSettings(@Positive int maxAttempts, Duration window) {
        public RateLimitSettings {
            if (window == null || !window.isPositive() || window.getNano() != 0) {
                throw new IllegalArgumentException("Rate window must be a positive whole number of seconds");
            }
        }
    }

    public record HistorySettings(@Positive @Max(HistorySettings.MAX_LIMIT) int defaultLimit) {
        public static final int MAX_LIMIT = 100;
    }

    public record ChannelSettings(
            @NotNull(message = "Channel enabled flag is required") Boolean enabled,
            String provider,
            DeliveryResult result,
            @Positive int targetFailureThreshold,
            @NotNull @Valid CircuitBreakerSettings circuitBreaker
    ) {}

    public record CircuitBreakerSettings(@Positive int failureThreshold, Duration recoveryTime) {
        public CircuitBreakerSettings {
            if (recoveryTime == null || !recoveryTime.isPositive()) {
                throw new IllegalArgumentException("Recovery time must be positive");
            }
        }
    }
}
