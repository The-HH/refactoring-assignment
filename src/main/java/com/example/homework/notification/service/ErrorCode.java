package com.example.homework.notification.service;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

@Getter
@RequiredArgsConstructor
public enum ErrorCode {
    INVALID_REQUEST(HttpStatus.BAD_REQUEST, "Invalid request"),
    RECIPIENT_BLOCKED(HttpStatus.FORBIDDEN, "Recipient blocked"),
    TARGET_SUPPRESSED(HttpStatus.FORBIDDEN, "Target suppressed"),
    DISPATCH_NOT_FOUND(HttpStatus.NOT_FOUND, "Dispatch not found"),
    NOT_FOUND(HttpStatus.NOT_FOUND, "Not found"),
    METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED, "Method not allowed"),
    NOT_ACCEPTABLE(HttpStatus.NOT_ACCEPTABLE, "Not acceptable"),
    UNSUPPORTED_MEDIA_TYPE(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Unsupported media type"),
    UNSUPPORTED_CHANNEL(HttpStatus.UNPROCESSABLE_CONTENT, "Unsupported channel"),
    TARGET_FAILURE(HttpStatus.UNPROCESSABLE_CONTENT, "Target failure"),
    RATE_LIMITED(HttpStatus.TOO_MANY_REQUESTS, "Rate limit exceeded"),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "Internal error"),
    CHANNEL_FAILURE(HttpStatus.BAD_GATEWAY, "Channel failure"),
    CIRCUIT_OPEN(HttpStatus.SERVICE_UNAVAILABLE, "Channel temporarily unavailable"),
    SERVICE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "Service unavailable");

    private final HttpStatus status;

    private final String title;
}
