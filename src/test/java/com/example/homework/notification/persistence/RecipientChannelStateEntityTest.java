package com.example.homework.notification.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.homework.notification.domain.DeliveryResult;
import org.junit.jupiter.api.Test;

class RecipientChannelStateEntityTest {
    @Test
    void onlySuccessResetsTheStreakAndSuppressionRequiresManualRelease() {
        RecipientChannelStateEntity state = new RecipientChannelStateEntity(new RecipientEntity("buyer"), "EMAIL");
        state.record(DeliveryResult.TARGET_FAILURE, 2);
        state.record(DeliveryResult.SUCCESS, 2);
        state.record(DeliveryResult.TARGET_FAILURE, 2);
        assertThat(state.suppressed()).isFalse();
        state.record(DeliveryResult.CHANNEL_FAILURE, 2);
        state.record(DeliveryResult.UNKNOWN_FAILURE, 2);
        state.record(DeliveryResult.TARGET_FAILURE, 2);
        assertThat(state.suppressed()).isTrue();
        state.record(DeliveryResult.SUCCESS, 10);
        assertThat(state.suppressed()).isTrue();
    }
}
