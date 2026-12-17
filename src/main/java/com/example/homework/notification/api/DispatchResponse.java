package com.example.homework.notification.api;

import com.example.homework.notification.domain.Dispatch;
import com.example.homework.notification.domain.DispatchStatus;
import com.example.homework.notification.domain.FailureReason;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;

@Schema(requiredProperties = {"id", "channel", "recipient", "payload", "status", "failureReason", "createdAt", "completedAt"})
public record DispatchResponse(
        long id,
        String channel,
        String recipient,
        String payload,
        DispatchStatus status,
        @Schema(description = "Null for SENT", nullable = true) FailureReason failureReason,
        Instant createdAt,
        Instant completedAt
) {
    static DispatchResponse from(Dispatch dispatch) {
        return new DispatchResponse(
                dispatch.id(),
                dispatch.type(),
                dispatch.target(),
                dispatch.payload(),
                dispatch.status(),
                dispatch.failureReason(),
                dispatch.createdAt(),
                dispatch.completedAt()
        );
    }
}
