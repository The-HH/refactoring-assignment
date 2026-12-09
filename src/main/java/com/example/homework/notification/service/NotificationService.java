package com.example.homework.notification.service;

import com.example.homework.notification.channel.EmailChannel;
import com.example.homework.notification.channel.NotificationChannel;
import com.example.homework.notification.channel.PushChannel;
import com.example.homework.notification.channel.SmsChannel;
import com.example.homework.notification.domain.Dispatch;
import com.example.homework.notification.domain.DispatchStatus;
import com.example.homework.notification.persistence.DispatchRepository;

import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;

@Service
public class NotificationService {
    private final DispatchRepository repository;
    private final Map<String, NotificationChannel> channels;

    NotificationService(DispatchRepository repository, EmailChannel email, SmsChannel sms, PushChannel push) {
        this.repository = repository;
        this.channels = Map.of("EMAIL", email, "SMS", sms, "PUSH", push);
    }

    public synchronized Dispatch send(String type, String target, String payload) throws Exception {
        String safeType = type != null ? type.trim().toUpperCase() : "";
        String safeTarget = target != null ? target.trim() : null;
        String safePayload = payload != null ? payload : "";

        if (safeTarget == null || safeTarget.isEmpty()) {
            throw new IllegalArgumentException("Target is mandatory.");
        }

        if (safeTarget.toLowerCase().contains("blocked") || repository.countRecentAttempts(safeTarget) >= 3) {
            throw new RuntimeException("Business Rule Violation: User is blacklisted or rate-limited by DB policy.");
        }

        int failureCount = repository.getFailureCount();
        long id = repository.openDispatch(safeType, safeTarget, safePayload, failureCount);

        if (failureCount >= 3) {
            String message = "Circuit breaker OPEN via database state.";
            repository.completeDispatch(id, DispatchStatus.REJECTED, failureCount, message);
            throw new RuntimeException(message);
        }

        NotificationChannel channel = channels.get(safeType);
        if (channel == null) {
            repository.completeDispatch(id, DispatchStatus.UNKNOWN, failureCount, "Unsupported type: " + safeType);
            throw new Exception("Unsupported type: " + type);
        }

        try {
            channel.deliver(safeTarget, safePayload);
        } catch (Exception failure) {
            repository.completeDispatch(id, DispatchStatus.FAILED, failureCount + 1, failure.getMessage());
            throw failure;
        }

        repository.completeDispatch(id, DispatchStatus.SENT, 0, "SENT");
        return repository.findById(id);
    }

    public List<Dispatch> getHistory() {
        return repository.getHistory();
    }

    public Dispatch getLatestState() {
        return repository.getLatestState();
    }
}
