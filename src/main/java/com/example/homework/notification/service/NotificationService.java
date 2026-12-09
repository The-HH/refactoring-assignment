package com.example.homework.notification.service;

import com.example.homework.notification.channel.EmailChannel;
import com.example.homework.notification.channel.NotificationChannel;
import com.example.homework.notification.channel.PushChannel;
import com.example.homework.notification.channel.SmsChannel;
import com.example.homework.notification.domain.Dispatch;
import com.example.homework.notification.domain.DispatchStatus;
import com.example.homework.notification.persistence.DispatchRepository;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class NotificationService {
    private static final String RECIPIENT_POLICY_MESSAGE =
            "Business Rule Violation: User is blacklisted or rate-limited by DB policy.";
    private static final String CIRCUIT_OPEN_MESSAGE = "Circuit breaker OPEN via database state.";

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

    public Dispatch send(String type, String target, String payload) throws Exception {
        String safeType = type != null ? type.trim().toUpperCase() : "";
        String safeTarget = target != null ? target.trim() : null;
        String safePayload = payload != null ? payload : "";

        if (safeTarget == null || safeTarget.isEmpty()) {
            throw new IllegalArgumentException("Target is mandatory.");
        }

        if (safeTarget.toLowerCase().contains("blocked")) {
            throw new RuntimeException(RECIPIENT_POLICY_MESSAGE);
        }

        SendResult result = transaction.execute(ignored -> sendInTransaction(type, safeType, safeTarget, safePayload));
        if (result.failure() != null) {
            throw result.failure();
        }
        return result.dispatch();
    }

    private SendResult sendInTransaction(String originalType, String type, String target, String payload) {
        int failureCount = repository.lockStateAndGetFailureCount();
        Instant startedAt = Instant.ofEpochMilli(System.currentTimeMillis());
        if (repository.countRecentAttempts(target, startedAt.minusSeconds(60)) >= 3) {
            throw new RuntimeException(RECIPIENT_POLICY_MESSAGE);
        }

        if (failureCount >= 3) {
            Dispatch dispatch = repository.saveResult(type, target, payload, startedAt,
                    DispatchStatus.REJECTED, failureCount, CIRCUIT_OPEN_MESSAGE);
            return new SendResult(dispatch, new RuntimeException(CIRCUIT_OPEN_MESSAGE));
        }

        NotificationChannel channel = channels.get(type);
        if (channel == null) {
            Dispatch dispatch = repository.saveResult(type, target, payload, startedAt,
                    DispatchStatus.UNKNOWN, failureCount, "Unsupported type: " + type);
            return new SendResult(dispatch, new Exception("Unsupported type: " + originalType));
        }

        try {
            channel.deliver(target, payload);
        } catch (RuntimeException failure) {
            Dispatch dispatch = repository.saveResult(type, target, payload, startedAt,
                    DispatchStatus.FAILED, failureCount + 1, failure.getMessage());
            return new SendResult(dispatch, failure);
        }

        return new SendResult(repository.saveResult(type, target, payload, startedAt,
                DispatchStatus.SENT, 0, "SENT"), null);
    }

    public List<Dispatch> getHistory() {
        return repository.getHistory();
    }

    public Dispatch getLatestState() {
        return repository.getLatestState();
    }

    private record SendResult(Dispatch dispatch, Exception failure) {
    }
}
