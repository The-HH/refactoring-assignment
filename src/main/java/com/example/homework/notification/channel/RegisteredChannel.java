package com.example.homework.notification.channel;

import com.example.homework.notification.config.DispatchProperties.CircuitBreakerSettings;

public record RegisteredChannel(
        String name,
        NotificationChannel adapter,
        CircuitBreakerSettings circuitBreaker,
        int targetFailureThreshold
) {}
