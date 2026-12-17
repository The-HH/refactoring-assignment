package com.example.homework.notification.service;

import lombok.Getter;
import lombok.experimental.Accessors;

@Getter
@Accessors(fluent = true)
public class DispatchException extends RuntimeException {
    private final ErrorCode code;
    private final Long dispatchId;
    private final Long retryAfterSeconds;

    DispatchException(ErrorCode code) {
        this(code, null, null);
    }

    DispatchException(ErrorCode code, Long dispatchId, Long retryAfterSeconds) {
        super(code.name());
        this.code = code;
        this.dispatchId = dispatchId;
        this.retryAfterSeconds = retryAfterSeconds;
    }
}
