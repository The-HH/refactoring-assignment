package com.example.homework.notification.api;

public record CreateDispatchRequest(
        String type,
        String target,
        String payload
) {
}
