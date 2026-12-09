package com.example.homework.notification.api;

import com.example.homework.notification.domain.Dispatch;

import java.sql.Timestamp;

public record LegacyNotificationResponse(
        long id,
        String type,
        String target,
        String payload,
        String status,
        int failureCount,
        int dispatchCount,
        String blocked,
        String message,
        Timestamp createdAt,
        Timestamp updatedAt
) {
    static LegacyNotificationResponse from(Dispatch dispatch) {
        return new LegacyNotificationResponse(
                dispatch.id(),
                dispatch.type(),
                dispatch.target(),
                dispatch.payload(),
                dispatch.status().code(),
                dispatch.failureCount(),
                dispatch.dispatchCount(),
                dispatch.blocked(),
                dispatch.message(),
                dispatch.createdAt(),
                dispatch.updatedAt()
        );
    }
}
