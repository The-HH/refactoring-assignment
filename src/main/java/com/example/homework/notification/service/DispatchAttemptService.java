package com.example.homework.notification.service;

import com.example.homework.notification.channel.NotificationChannel;
import com.example.homework.notification.channel.RegisteredChannel;
import com.example.homework.notification.config.DispatchProperties;
import com.example.homework.notification.domain.DeliveryResult;
import com.example.homework.notification.domain.Dispatch;
import com.example.homework.notification.domain.FailureReason;
import com.example.homework.notification.persistence.ChannelStateEntity;
import com.example.homework.notification.persistence.DispatchPersistence;
import com.example.homework.notification.persistence.RecipientChannelStateEntity;
import com.example.homework.notification.persistence.RecipientEntity;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.time.Instant;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public class DispatchAttemptService {
    private final DispatchPersistence persistence;
    private final DispatchProperties properties;

    // Business outcomes must commit before Spring MVC handles the exception.
    @Transactional(isolation = Isolation.READ_COMMITTED, noRollbackFor = DispatchException.class)
    public Dispatch send(RegisteredChannel channel, String target, String payload) {
        String channelName = channel.name();
        RecipientEntity recipient = requireRecipient(target);
        long locksAcquiredAt = System.nanoTime();
        registerLockDurationLog(channelName, locksAcquiredAt);
        Optional<RecipientChannelStateEntity> existingState = findUnsuppressedRecipientChannelState(recipient, channelName);
        Instant startedAt = enforceRateLimit(recipient);
        ChannelStateEntity channelState = persistence.lockChannel(channelName);
        rejectIfCircuitOpen(channelState, channelName, recipient, payload, startedAt);

        RecipientChannelStateEntity recipientChannelState = existingState
                .orElseGet(() -> persistence.createRecipientChannelState(recipient, channelName));
        DeliveryResult result = deliver(channel.name(), channel.adapter(), target, payload);
        Dispatch dispatch = persistence.recordDispatch(channelName, recipient, payload, startedAt, FailureReason.from(result));
        channelState.record(result, dispatch.completedAt(), channel.circuitBreaker());
        recipientChannelState.record(result, channel.targetFailureThreshold());
        logAfterCommit(dispatch);
        return returnOrThrow(result, dispatch);
    }

    private void registerLockDurationLog(String channelName, long startedAtNanos) {
        afterCompletion(status -> log.info(
                "Dispatch locks held channel={} lockHeldMs={} transaction={}",
                channelName, Duration.ofNanos(System.nanoTime() - startedAtNanos).toMillis(),
                status == TransactionSynchronization.STATUS_COMMITTED ? "committed" : "rolled_back"));
    }

    private RecipientEntity requireRecipient(String target) {
        return persistence.lockRecipient(target)
                .orElseThrow(() -> new DispatchException(ErrorCode.RECIPIENT_BLOCKED));
    }

    private Optional<RecipientChannelStateEntity> findUnsuppressedRecipientChannelState(
            RecipientEntity recipient, String channelName) {
        Optional<RecipientChannelStateEntity> state =
                persistence.findRecipientChannelState(recipient, channelName);
        if (state.filter(RecipientChannelStateEntity::suppressed).isPresent()) {
            afterCommit(() -> log.error("TARGET_SUPPRESSED channel={}", channelName));
            throw new DispatchException(ErrorCode.TARGET_SUPPRESSED);
        }
        return state;
    }

    private Dispatch returnOrThrow(DeliveryResult result, Dispatch dispatch) {
        return switch (result) {
            case SUCCESS -> dispatch;
            case TARGET_FAILURE -> throw new DispatchException(ErrorCode.TARGET_FAILURE, dispatch.id(), null);
            case CHANNEL_FAILURE -> throw new DispatchException(ErrorCode.CHANNEL_FAILURE, dispatch.id(), null);
            case UNKNOWN_FAILURE -> throw new DispatchException(ErrorCode.INTERNAL_ERROR, dispatch.id(), null);
        };
    }

    private Instant enforceRateLimit(RecipientEntity recipient) {
        DispatchProperties.RateLimitSettings rateLimit = properties.rateLimit();
        DispatchPersistence.Admission admission = persistence.checkRateLimit(
                recipient, rateLimit.window().toSeconds(), rateLimit.maxAttempts());
        if (admission.retryAfterSeconds() != null) {
            throw new DispatchException(ErrorCode.RATE_LIMITED, null, admission.retryAfterSeconds());
        }
        return admission.startedAt();
    }

    private void rejectIfCircuitOpen(
            ChannelStateEntity channelState, String channelName, RecipientEntity recipient,
            String payload, Instant startedAt) {
        Instant checkedAt = persistence.databaseTime();
        if (channelState.isOpenAt(checkedAt)) {
            Dispatch rejected = persistence.recordDispatch(channelName, recipient, payload, startedAt, FailureReason.CIRCUIT_OPEN);
            logAfterCommit(rejected);
            Duration remaining = Duration.between(checkedAt, channelState.recoveryAt());
            long seconds = remaining.getSeconds() + (remaining.getNano() == 0 ? 0 : 1);
            throw new DispatchException(ErrorCode.CIRCUIT_OPEN, rejected.id(), seconds);
        }
    }

    private void logAfterCommit(Dispatch dispatch) {
        afterCommit(() -> {
            if (dispatch.failureReason() == FailureReason.UNKNOWN_FAILURE) {
                log.error("UNKNOWN_FAILURE id={} channel={}", dispatch.id(), dispatch.type());
            }
            log.info("Dispatch id={} channel={} outcome={}", dispatch.id(), dispatch.type(), dispatch.status());
        });
    }

    private void afterCommit(Runnable action) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                action.run();
            }
        });
    }

    private void afterCompletion(java.util.function.IntConsumer action) {
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                action.accept(status);
            }
        });
    }

    private DeliveryResult deliver(
            String channelName, NotificationChannel adapter, String target, String payload) {
        try {
            return adapter.deliver(target, payload);
        } catch (RuntimeException failure) {
            // Log exception types only; provider messages may contain recipient data.
            log.error("Channel delivery failed channel={} exceptionTypes={}",
                    channelName, exceptionTypes(failure));
            return DeliveryResult.UNKNOWN_FAILURE;
        }
    }

    private String exceptionTypes(Throwable failure) {
        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        StringJoiner types = new StringJoiner(" <- ");
        for (Throwable cause = failure; cause != null && seen.add(cause); cause = cause.getCause()) {
            types.add(cause.getClass().getName());
        }
        return types.toString();
    }
}
