package com.example.homework.notification.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class DispatchStatusTest {

    @ParameterizedTest
    @CsvSource({"N, NEW", "S, SENT", "E, FAILED", "U, UNKNOWN", "R, REJECTED"})
    void preservesStoredAndHttpStatusCodes(String code, DispatchStatus status) {
        assertThat(DispatchStatus.fromCode(code)).isEqualTo(status);
        assertThat(status.code()).isEqualTo(code);
    }

    @Test
    void rejectsUnrecognizedStoredStatus() {
        assertThatIllegalArgumentException().isThrownBy(() -> DispatchStatus.fromCode("X"));
    }
}
