package com.example.homework.notification.service;

public class DispatchException extends RuntimeException {
    public enum Code {
        INVALID_REQUEST,
        DISPATCH_NOT_FOUND,
        RECIPIENT_BLOCKED,
        RATE_LIMITED,
        UNSUPPORTED_TYPE,
        DELIVERY_FAILED,
        CIRCUIT_OPEN
    }

    private final Code code;

    DispatchException(Code code, String message) {
        super(message);
        this.code = code;
    }

    DispatchException(Code code, RuntimeException cause) {
        super(cause.getMessage(), cause);
        this.code = code;
    }

    public Code code() {
        return code;
    }
}
