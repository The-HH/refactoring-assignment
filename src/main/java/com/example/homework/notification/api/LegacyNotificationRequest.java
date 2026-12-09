package com.example.homework.notification.api;

public record LegacyNotificationRequest(
        String type,
        String target,
        String payload
) {
}
