package com.example.homework.notification.domain;

import java.time.Instant;

public record Dispatch(
        long id,
        String type,
        String target,
        String payload,
        DispatchStatus status,
        FailureReason failureReason,
        Instant createdAt,
        Instant completedAt
) {
}
