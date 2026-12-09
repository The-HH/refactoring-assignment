package com.example.homework.notification.domain;

public enum DispatchStatus {
    NEW("N"),
    SENT("S"),
    FAILED("E"),
    UNKNOWN("U"),
    REJECTED("R");

    private final String code;

    DispatchStatus(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }

    public static DispatchStatus fromCode(String code) {
        for (DispatchStatus status : values()) {
            if (status.code.equals(code)) {
                return status;
            }
        }
        throw new IllegalArgumentException("Unknown dispatch status: " + code);
    }
}
