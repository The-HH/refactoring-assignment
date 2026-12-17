package com.example.homework.notification.domain;

public enum FailureReason {
    TARGET_FAILURE,
    CHANNEL_FAILURE,
    UNKNOWN_FAILURE,
    CIRCUIT_OPEN;

    public static FailureReason from(DeliveryResult result) {
        return switch (result) {
            case SUCCESS -> null;
            case TARGET_FAILURE -> TARGET_FAILURE;
            case CHANNEL_FAILURE -> CHANNEL_FAILURE;
            case UNKNOWN_FAILURE -> UNKNOWN_FAILURE;
        };
    }

    public static DispatchStatus statusFor(FailureReason reason) {
        if (reason == null) {
            return DispatchStatus.SENT;
        }
        return reason == CIRCUIT_OPEN ? DispatchStatus.REJECTED : DispatchStatus.FAILED;
    }
}
