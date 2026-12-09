package com.example.homework.notification.domain;

import java.sql.Timestamp;

public record Dispatch(
        long id,
        String type,
        String target,
        String payload,
        DispatchStatus status,
        int failureCount,
        int dispatchCount,
        String blocked,
        String message,
        Timestamp createdAt,
        Timestamp updatedAt
) {
}
