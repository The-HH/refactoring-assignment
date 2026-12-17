package com.example.homework.notification.persistence;

import com.example.homework.notification.config.DispatchProperties.CircuitBreakerSettings;
import com.example.homework.notification.domain.DeliveryResult;
import com.example.homework.notification.domain.Dispatch;
import java.util.Optional;
import com.example.homework.notification.domain.FailureReason;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.test.util.ReflectionTestUtils;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import static org.mockito.Mockito.mock;

@Transactional(propagation = Propagation.SUPPORTS)
public class NotificationTestData extends DispatchPersistence {
    private final List<DispatchEntity> history = new ArrayList<>();
    private final Map<String, ChannelStateEntity> channels = new HashMap<>();
    private final Map<String, RecipientEntity> recipients = new HashMap<>();
    private final Map<RecipientEntity, Map<String, RecipientChannelStateEntity>> pairs = new HashMap<>();
    private long elapsedSeconds;

    public NotificationTestData() {
        super(mock(RecipientRepository.class), mock(ChannelStateRepository.class), mock(DispatchRepository.class),
                mock(RecipientChannelStateRepository.class), mock(JdbcClient.class));
    }

    public void reset() {
        history.clear();
        channels.clear();
        recipients.clear();
        pairs.clear();
        elapsedSeconds = 0;
    }

    public void blockRecipient(String target) {
        ReflectionTestUtils.setField(ensureAndLockRecipient(RecipientEntity.lockKey(target)), "blocked", true);
    }

    public void unblockRecipient(String target) {
        ReflectionTestUtils.setField(ensureAndLockRecipient(RecipientEntity.lockKey(target)), "blocked", false);
    }

    public boolean hasChannels() { return !channels.isEmpty(); }

    public int channelFailures(String type) {
        return (int) ReflectionTestUtils.getField(channels.get(type), "failureCount");
    }

    public void openCircuit(String type) {
        CircuitBreakerSettings policy = new CircuitBreakerSettings(3, Duration.ofMinutes(1));
        for (int i = 0; i < 3; i++) {
            lockChannel(type).record(DeliveryResult.CHANNEL_FAILURE, databaseTime(), policy);
        }
    }

    public void expireChannelRecovery(String type) {
        if (!channels.get(type).isOpenAt(databaseTime())) {
            throw new IllegalStateException("Expected an open circuit");
        }
        elapsedSeconds += 61;
    }

    public void advanceSeconds(long seconds) {
        elapsedSeconds += seconds;
    }

    // Use the test class's transaction policy for the inherited locking logic.
    @Override
    public Optional<RecipientEntity> lockRecipient(String target) {
        return super.lockRecipient(target);
    }

    @Override
    public RecipientEntity ensureAndLockRecipient(String target) {
        return recipients.computeIfAbsent(target, RecipientEntity::new);
    }

    @Override
    public Admission checkRateLimit(RecipientEntity recipient, long windowSeconds, int maxAttempts) {
        Instant now = databaseTime();
        Instant cutoff = now.minusSeconds(windowSeconds);
        Long retryAfter = history.stream().map(DispatchEntity::toDomain)
                .filter(row -> row.target().equals(recipient.target()) && !row.createdAt().isBefore(cutoff))
                .skip(maxAttempts - 1L)
                .map(row -> java.time.Duration.between(now, row.createdAt()).getSeconds() + windowSeconds + 1)
                .findFirst().orElse(null);
        return new Admission(now, retryAfter);
    }

    @Override
    public Instant databaseTime() {
        return Instant.EPOCH.plusSeconds(elapsedSeconds);
    }

    @Override
    public ChannelStateEntity lockChannel(String type) {
        return channels.computeIfAbsent(type, ignored -> new ChannelStateEntity());
    }

    @Override
    public Dispatch recordDispatch(String type, RecipientEntity recipient, String payload, Instant startedAt,
                                   FailureReason reason) {
        DispatchEntity row = new DispatchEntity(type, recipient, payload, startedAt, reason);
        ReflectionTestUtils.setField(row, "id", history.size() + 1L);
        ReflectionTestUtils.setField(row, "completedAt", databaseTime());
        history.addFirst(row);
        return row.toDomain();
    }

    @Override
    public Optional<RecipientChannelStateEntity> findRecipientChannelState(RecipientEntity recipient, String channel) {
        return Optional.ofNullable(pairs.getOrDefault(recipient, Map.of()).get(channel));
    }

    @Override
    public RecipientChannelStateEntity createRecipientChannelState(RecipientEntity recipient, String channel) {
        RecipientChannelStateEntity pair = new RecipientChannelStateEntity(recipient, channel);
        pairs.computeIfAbsent(recipient, ignored -> new HashMap<>()).put(channel, pair);
        return pair;
    }

    @Override
    public Optional<Dispatch> findDispatch(long id) {
        return history.stream().map(DispatchEntity::toDomain).filter(row -> row.id() == id).findFirst();
    }

    @Override
    public List<Dispatch> findRecentDispatches(int limit) {
        return history.stream().limit(limit).map(DispatchEntity::toDomain).toList();
    }

    @Override
    public List<Dispatch> findRecentDispatches(int limit, Long beforeId) {
        return history.stream().map(DispatchEntity::toDomain)
                .filter(dispatch -> beforeId == null || dispatch.id() < beforeId)
                .limit(limit)
                .toList();
    }
}
