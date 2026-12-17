package com.example.homework.notification.service;

import com.example.homework.notification.channel.ChannelRegistry;
import com.example.homework.notification.channel.RegisteredChannel;
import com.example.homework.notification.channel.NotificationChannel;
import com.example.homework.notification.domain.DeliveryResult;
import com.example.homework.notification.domain.Dispatch;
import com.example.homework.notification.domain.DispatchStatus;
import com.example.homework.notification.persistence.NotificationTestData;
import com.example.homework.notification.support.NotificationIntegrationTest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.TransactionExecutionListener;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;

@ActiveProfiles({"test", "dispatch-scenarios"})
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
public class DispatchServiceIntegrationTest extends NotificationIntegrationTest {

    @Autowired
    private DispatchService service;

    @MockitoSpyBean
    private ChannelRegistry channels;

    @MockitoSpyBean
    private NotificationTestData testData;

    private NotificationChannel smsAdapter() {
        NotificationChannel adapter = mock(NotificationChannel.class);
        useAdapter("SMS", adapter);
        return adapter;
    }

    private void useAdapter(String name, NotificationChannel adapter) {
        RegisteredChannel channel = channels.find(name).orElseThrow();
        RegisteredChannel replacement = new RegisteredChannel(channel.name(), adapter,
                channel.circuitBreaker(), channel.targetFailureThreshold());
        doReturn(Optional.of(replacement)).when(channels).find(name);
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void suppressionPrecedesRateLimitAndSurvivesWindowExpiry(CapturedOutput output) {
        NotificationChannel adapter = smsAdapter();
        String target = "private-recipient";
        when(adapter.deliver(target, "denied")).thenReturn(DeliveryResult.TARGET_FAILURE);
        for (int attempt = 0; attempt < 3; attempt++) {
            assertDenied("SMS", target, ErrorCode.TARGET_FAILURE);
        }
        assertThat(output.getAll()).doesNotContain("TARGET_SUPPRESSED");
        testData.blockRecipient(target);
        assertDenied("SMS", target, ErrorCode.RECIPIENT_BLOCKED);
        testData.unblockRecipient(target);
        assertDenied("SMS", target, ErrorCode.TARGET_SUPPRESSED);
        assertDenied("PUSH", target, ErrorCode.RATE_LIMITED);
        testData.advanceSeconds(3600);
        service.send("PUSH", target, "allowed");
        assertDenied("SMS", target, ErrorCode.TARGET_SUPPRESSED);
        verify(adapter, times(3)).deliver(target, "denied");
        verifyNoMoreInteractions(adapter);
        assertThat(service.findRecentDispatches()).hasSize(4);
        assertThat(output.getAll().lines().filter(line -> line.contains("TARGET_SUPPRESSED")))
                .hasSize(2).allMatch(line -> line.contains("ERROR"));
        assertThat(output.getAll()).doesNotContain(target, "denied");
    }

    @Test
    @ExtendWith(OutputCaptureExtension.class)
    void unknownFailuresPreserveBothStreaksAndLogNoPrivateData(CapturedOutput output) {
        NotificationChannel adapter = smsAdapter();
        String target = "private-target";
        when(adapter.deliver(target, "denied")).thenReturn(DeliveryResult.TARGET_FAILURE,
                DeliveryResult.TARGET_FAILURE, DeliveryResult.CHANNEL_FAILURE, DeliveryResult.UNKNOWN_FAILURE)
                .thenThrow(new IllegalStateException("private-target private-message"))
                .thenReturn(DeliveryResult.TARGET_FAILURE);
        for (int count : List.of(0, 0, 1)) {
            assertDenied("SMS", target, count == 0 ? ErrorCode.TARGET_FAILURE : ErrorCode.CHANNEL_FAILURE);
            assertThat(testData.channelFailures("SMS")).isEqualTo(count);
        }
        testData.advanceSeconds(125);
        for (int count : List.of(1, 1, 0)) {
            assertDenied("SMS", target, count == 0 ? ErrorCode.TARGET_FAILURE : ErrorCode.INTERNAL_ERROR);
            assertThat(testData.channelFailures("SMS")).isEqualTo(count);
        }
        assertThat(output.getAll().lines().filter(line -> line.contains("ERROR") && line.contains("UNKNOWN_FAILURE")))
                .hasSize(2);
        assertThat(output.getAll()).contains("exceptionTypes=java.lang.IllegalStateException")
                .doesNotContain("private-target", "private-message", "denied");
        assertDenied("SMS", target, ErrorCode.TARGET_SUPPRESSED);
        assertThat(output.getAll()).containsOnlyOnce("TARGET_SUPPRESSED")
                .doesNotContain(target, "private-message", "denied");
    }

    @Test
    void blockIsSharedButRateLimitAndHistoryPreserveExactSpelling() {
        String first = "Buyer";
        String other = "buyer";
        testData.blockRecipient(first);
        assertDenied("SMS", other, ErrorCode.RECIPIENT_BLOCKED);
        testData.unblockRecipient(other);

        for (int attempt = 0; attempt < 3; attempt++) {
            service.send("SMS", first, "hello");
        }
        assertDenied("SMS", first, ErrorCode.RATE_LIMITED);
        service.send("SMS", other, "hello");
        assertThat(service.findRecentDispatches()).extracting(Dispatch::target).containsExactly(other, first, first, first);
    }

    @Test
    void historyWriteFailureAbortsAttemptBeforeStateUpdates(@Autowired AbstractPlatformTransactionManager manager) {
        TransactionExecutionListener listener = mock(TransactionExecutionListener.class);
        manager.addListener(listener);
        try {
            doThrow(new DataIntegrityViolationException("failed insert")).when(testData)
                    .recordDispatch(any(), any(), any(), any(), any());
            assertThrows(DataIntegrityViolationException.class,
                    () -> service.send("EMAIL_FAILURE", "buyer", "hello"));
            verify(listener).afterRollback(any(), isNull());
            assertThat(service.findRecentDispatches()).isEmpty();
            assertThat(testData.channelFailures("EMAIL_FAILURE")).isZero();
        } finally {
            manager.getTransactionExecutionListeners().remove(listener);
        }
    }

    @Test
    void unsupportedChannelWinsOverBlockAndSkipsTransaction(@Autowired AbstractPlatformTransactionManager manager) {
        TransactionExecutionListener listener = mock(TransactionExecutionListener.class);
        manager.addListener(listener);
        try {
            testData.blockRecipient("buyer");
            assertDenied("FAX", "buyer", ErrorCode.UNSUPPORTED_CHANNEL);
            assertDenied("WHATSAPP", "buyer", ErrorCode.UNSUPPORTED_CHANNEL);
            verifyNoInteractions(listener);
            assertThat(testData.hasChannels()).isFalse();

            assertDenied("SMS", "buyer", ErrorCode.RECIPIENT_BLOCKED);
            verify(listener).beforeBegin(any());
            verify(listener).beforeCommit(any());
            assertThat(service.findRecentDispatches()).isEmpty();
        } finally {
            manager.getTransactionExecutionListeners().remove(listener);
        }
    }

    @Test
    void channelFailureThresholdOpensCircuitAndSuccessOnAnotherChannelDoesNotResetIt() {
        String failingTarget = "error-user@example.com";
        for (int i = 0; i < 2; i++) {
            assertDenied("EMAIL_FAILURE", failingTarget, ErrorCode.CHANNEL_FAILURE);
        }
        assertThat(testData.channelFailures("EMAIL_FAILURE")).isEqualTo(2);

        assertThat(service.send("SMS", "ok-user@example.com", "hello").status()).isEqualTo(DispatchStatus.SENT);
        assertThat(testData.channelFailures("EMAIL_FAILURE")).isEqualTo(2);
        assertThat(testData.channelFailures("SMS")).isZero();

        assertDenied(" email_failure ", failingTarget, ErrorCode.CHANNEL_FAILURE);
        assertThat(testData.channelFailures("EMAIL_FAILURE")).isEqualTo(3);

        DispatchException failure = assertThrows(DispatchException.class,
                () -> service.send("EMAIL_FAILURE", "ok-user@example.com", "hello"));
        assertThat(failure.code()).isEqualTo(ErrorCode.CIRCUIT_OPEN);

        Dispatch latest = service.findRecentDispatches(1).getFirst();
        assertThat(latest.status()).isEqualTo(DispatchStatus.REJECTED);
        assertThat(testData.channelFailures("EMAIL_FAILURE")).isEqualTo(3);
        assertThat(service.findRecentDispatches()).hasSize(5);
        assertThat(service.findRecentDispatches(1).getFirst().type()).isEqualTo("EMAIL_FAILURE");
    }

    @Test
    void admissionChecksPrecedeDeliveryAndCountRejectionsAcrossChannels() {
        NotificationChannel adapter = mock(NotificationChannel.class);
        useAdapter("SMS", adapter);
        useAdapter("PUSH", adapter);
        when(adapter.deliver("unblocked", "allowed")).thenReturn(DeliveryResult.SUCCESS);
        testData.openCircuit("PUSH");
        for (int attempt = 0; attempt < 3; attempt++) {
            assertDenied("PUSH", "unblocked", ErrorCode.CIRCUIT_OPEN);
        }
        assertDenied("SMS", "unblocked", ErrorCode.RATE_LIMITED);
        assertThat(service.findRecentDispatches()).hasSize(3)
                .extracting(Dispatch::status).containsOnly(DispatchStatus.REJECTED);
        assertThat(testData.channelFailures("PUSH")).isEqualTo(3);

        testData.expireChannelRecovery("PUSH");
        assertThat(service.send("PUSH", "unblocked", "allowed").status()).isEqualTo(DispatchStatus.SENT);
        verify(adapter).deliver("unblocked", "allowed");
        verifyNoMoreInteractions(adapter);
        assertThat(service.findRecentDispatches()).hasSize(4);
    }

    private void assertDenied(String channel, String target, ErrorCode code) {
        DispatchException failure = assertThrows(DispatchException.class, () -> service.send(channel, target, "denied"));
        assertThat(failure.code()).isEqualTo(code);
    }

    @Test
    void dispatchTimesEncloseDeliveryAndMatchStoredValues() {
        NotificationChannel adapter = smsAdapter();
        AtomicReference<Instant> duringDelivery = new AtomicReference<Instant>();
        when(adapter.deliver("timing", "hello")).thenAnswer(call -> {
            testData.advanceSeconds(1);
            duringDelivery.set(testData.databaseTime());
            testData.advanceSeconds(1);
            return DeliveryResult.SUCCESS;
        });

        Dispatch sent = service.send("SMS", "timing", "hello");

        assertThat(sent.createdAt()).isBefore(duringDelivery.get());
        assertThat(duringDelivery.get()).isBefore(sent.completedAt());
        assertThat(service.findRecentDispatches(1).getFirst()).isEqualTo(sent);
    }

}
