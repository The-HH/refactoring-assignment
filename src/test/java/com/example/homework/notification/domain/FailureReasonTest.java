package com.example.homework.notification.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class FailureReasonTest {
    @ParameterizedTest
    @CsvSource({
            "SUCCESS, SENT,",
            "TARGET_FAILURE, FAILED, TARGET_FAILURE",
            "CHANNEL_FAILURE, FAILED, CHANNEL_FAILURE",
            "UNKNOWN_FAILURE, FAILED, UNKNOWN_FAILURE"
    })
    void mapsProviderOutcome(DeliveryResult result, DispatchStatus status, FailureReason reason) {
        assertThat(FailureReason.from(result)).isEqualTo(reason);
        assertThat(FailureReason.statusFor(reason)).isEqualTo(status);
    }
}
