package com.example.homework.notification.service;

import com.example.homework.notification.channel.EmailChannel;
import com.example.homework.notification.channel.NotificationChannel;
import com.example.homework.notification.channel.PushChannel;
import com.example.homework.notification.channel.SmsChannel;
import com.example.homework.notification.domain.Dispatch;
import com.example.homework.notification.domain.DispatchStatus;
import com.example.homework.notification.persistence.DispatchRepository;
import com.example.homework.notification.service.DispatchException.Code;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class NotificationService {
    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);
    private static final String CIRCUIT_OPEN_MESSAGE = "Circuit breaker OPEN via database state.";
    private static final Pattern BLANK_TARGET = Pattern.compile("\\p{IsWhite_Space}*");

    private final DispatchRepository repository;
    private final Map<String, NotificationChannel> channels;
    private final TransactionTemplate transaction;

    NotificationService(DispatchRepository repository, EmailChannel email, SmsChannel sms, PushChannel push,
                        PlatformTransactionManager transactionManager) {
        this.repository = repository;
        this.channels = Map.of("EMAIL", email, "SMS", sms, "PUSH", push);
        this.transaction = new TransactionTemplate(transactionManager);
        this.transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    public Dispatch send(String type, String target, String payload) {
        String safeType = type != null ? type.trim().toUpperCase(Locale.ROOT) : "";
        String safeTarget = target != null ? target.trim() : null;
        String safePayload = payload != null ? payload : "";

        if (safeTarget == null || BLANK_TARGET.matcher(safeTarget).matches()) {
            throw new DispatchException(Code.INVALID_REQUEST, "Target is mandatory.");
        }

        if (safeTarget.length() > 255) {
            throw new DispatchException(Code.INVALID_REQUEST, "Target must be at most 255 characters.");
        }
        if (safeType.length() > 32) {
            throw new DispatchException(Code.INVALID_REQUEST, "Type must be at most 32 characters.");
        }
        if (safeTarget.toLowerCase(Locale.ROOT).contains("blocked")) {
            throw new DispatchException(Code.RECIPIENT_BLOCKED, "Recipient is blocked.");
        }

        SendResult result = transaction.execute(ignored -> sendInTransaction(type, safeType, safeTarget, safePayload));
        Dispatch dispatch = result.dispatch();
        String channel = channels.containsKey(dispatch.type()) ? dispatch.type() : "UNKNOWN";
        log.info("Dispatch id={} channel={} outcome={}", dispatch.id(), channel, dispatch.status());
        if (result.failure() != null) {
            throw result.failure();
        }
        return dispatch;
    }

    private SendResult sendInTransaction(String originalType, String type, String target, String payload) {
        int failureCount = repository.lockStateAndGetFailureCount();
        if (repository.isRecipientBlocked(target)) {
            throw new DispatchException(Code.RECIPIENT_BLOCKED, "Recipient is blocked.");
        }
        LocalDateTime startedAt = repository.databaseTime();
        if (repository.countAttemptsSince(target, startedAt.minusSeconds(60)) >= 3) {
            throw new DispatchException(Code.RATE_LIMITED, "Recipient has reached the one-minute dispatch limit.");
        }

        if (failureCount >= 3) {
            Dispatch dispatch = repository.recordDispatch(type, target, payload, startedAt,
                    DispatchStatus.REJECTED, failureCount, CIRCUIT_OPEN_MESSAGE);
            return new SendResult(dispatch, new DispatchException(Code.CIRCUIT_OPEN, CIRCUIT_OPEN_MESSAGE));
        }

        NotificationChannel channel = channels.get(type);
        if (channel == null) {
            Dispatch dispatch = repository.recordDispatch(type, target, payload, startedAt,
                    DispatchStatus.UNKNOWN, failureCount, "Unsupported type: " + type);
            return new SendResult(dispatch, new DispatchException(Code.UNSUPPORTED_TYPE, "Unsupported type: " + originalType));
        }

        try {
            channel.deliver(target, payload);
        } catch (RuntimeException failure) {
            Dispatch dispatch = repository.recordDispatch(type, target, payload, startedAt,
                    DispatchStatus.FAILED, failureCount + 1, failure.getMessage());
            return new SendResult(dispatch, new DispatchException(Code.DELIVERY_FAILED, failure));
        }

        return new SendResult(repository.recordDispatch(type, target, payload, startedAt,
                DispatchStatus.SENT, 0, "SENT"), null);
    }

    public Dispatch updatePayload(long id, String payload) {
        if (payload == null) {
            throw new DispatchException(Code.INVALID_REQUEST, "Payload is mandatory.");
        }
        return transaction.execute(ignored -> {
            Dispatch updated = repository.updatePayload(id, payload);
            if (updated == null) {
                throw new DispatchException(Code.DISPATCH_NOT_FOUND, "Notification dispatch was not found.");
            }
            return updated;
        });
    }

    public List<Dispatch> getHistory() {
        return repository.getHistory();
    }

    public Dispatch findLatestDispatch() {
        return repository.findLatestDispatch();
    }

    private record SendResult(Dispatch dispatch, DispatchException failure) {
    }
}
