package com.example.homework.notification.channel;

import com.example.homework.notification.domain.Dispatch;
import com.example.homework.notification.domain.DispatchStatus;
import com.example.homework.notification.service.ErrorCode;
import com.example.homework.notification.domain.FailureReason;
import com.example.homework.notification.service.DispatchException;
import com.example.homework.notification.service.DispatchService;
import com.example.homework.notification.support.NotificationIntegrationTest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;


import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@ActiveProfiles("local")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE, properties = {
        "notification.rate-limit.window=9s", "notification.rate-limit.max-attempts=2",
        "notification.channels.PUSH.target-failure-threshold=3"
})
class ChannelDispatchIntegrationTest extends NotificationIntegrationTest {
    @Autowired
    private DispatchService service;

    @Test
    void defaultChannelsPersistOnlyConfiguredOutcomes() {
        assertFailure("EMAIL", ErrorCode.CHANNEL_FAILURE, FailureReason.CHANNEL_FAILURE);
        assertFailure("PUSH", ErrorCode.TARGET_FAILURE, FailureReason.TARGET_FAILURE);
        assertThat(service.send("SMS", "recipient", "hello").status()).isEqualTo(DispatchStatus.SENT);
        assertFailure("WHATSAPP", ErrorCode.INTERNAL_ERROR, FailureReason.UNKNOWN_FAILURE);

        DispatchException unsupported = assertThrows(DispatchException.class, () -> service.send("FAX", "other", "hello"));
        assertThat(unsupported.code()).isEqualTo(ErrorCode.UNSUPPORTED_CHANNEL);
        assertThat(service.findRecentDispatches()).hasSize(4);
        assertThat(service.findRecentDispatches(1).getFirst().type()).isEqualTo("WHATSAPP");
    }

    private void assertFailure(String type, ErrorCode code, FailureReason reason) {
        DispatchException failure = assertThrows(DispatchException.class, () -> service.send(type, type + "-user", "hello"));
        assertThat(failure.code()).isEqualTo(code);
        Dispatch stored = service.findRecentDispatches(1).getFirst();
        assertThat(stored.type()).isEqualTo(type);
        assertThat(stored.status()).isEqualTo(DispatchStatus.FAILED);
        assertThat(stored.failureReason()).isEqualTo(reason);
    }
}
