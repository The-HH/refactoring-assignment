package com.example.homework.notification.persistence;

import com.example.homework.notification.domain.Dispatch;
import com.example.homework.notification.domain.FailureReason;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.Limit;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

@Repository
@ConditionalOnProperty(name = "notification.persistence.enabled", matchIfMissing = true)
@Transactional(propagation = Propagation.MANDATORY)
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public class DispatchPersistence {
    private final RecipientRepository recipients;
    private final ChannelStateRepository channelStates;
    private final DispatchRepository dispatches;
    private final RecipientChannelStateRepository recipientChannelStates;
    private final JdbcClient jdbcClient;

    public record Admission(Instant startedAt, Long retryAfterSeconds) { }

    public Optional<RecipientEntity> lockRecipient(String target) {
        String key = RecipientEntity.lockKey(target);
        RecipientEntity shared = ensureAndLockRecipient(key);
        if (shared.blocked()) {
            return Optional.empty();
        }
        return Optional.of(key.equals(target) ? shared : ensureAndLockRecipient(target));
    }

    RecipientEntity ensureAndLockRecipient(String target) {
        recipients.ensureExists(target);
        return recipients.findByTarget(target);
    }

    public Admission checkRateLimit(RecipientEntity recipient, long windowSeconds, int maxAttempts) {
        return jdbcClient.sql("select started_at, retry_after_seconds from dispatch_admission(?, ?, ?)")
                .param(recipient.id()).param(windowSeconds).param(maxAttempts)
                .query((resultSet, rowNumber) -> new Admission(
                        resultSet.getObject("started_at", OffsetDateTime.class).toInstant(),
                        resultSet.getObject("retry_after_seconds", Long.class)))
                .single();
    }

    public Instant databaseTime() {
        return jdbcClient.sql("select clock_timestamp()").query(OffsetDateTime.class).single().toInstant();
    }

    public ChannelStateEntity lockChannel(String channel) {
        channelStates.ensureExists(channel);
        return channelStates.findByChannel(channel);
    }

    public Dispatch recordDispatch(
            String type, RecipientEntity recipient, String payload,
            Instant startedAt, FailureReason reason) {
        DispatchEntity dispatchEntity = new DispatchEntity(type, recipient, payload, startedAt, reason);
        return dispatches.saveAndFlush(dispatchEntity).toDomain();
    }

    public Optional<RecipientChannelStateEntity> findRecipientChannelState(RecipientEntity recipient, String channel) {
        return recipientChannelStates.findByRecipientAndChannel(recipient, channel);
    }

    public RecipientChannelStateEntity createRecipientChannelState(RecipientEntity recipient, String channel) {
        return recipientChannelStates.save(new RecipientChannelStateEntity(recipient, channel));
    }

    @Transactional(readOnly = true)
    public Optional<Dispatch> findDispatch(long id) {
        return dispatches.findById(id).map(DispatchEntity::toDomain);
    }

    @Transactional(readOnly = true)
    public List<Dispatch> findRecentDispatches(int limit) {
        return findRecentDispatches(limit, null);
    }

    @Transactional(readOnly = true)
    public List<Dispatch> findRecentDispatches(int limit, Long beforeId) {
        List<DispatchEntity> page = beforeId == null
                ? dispatches.findByOrderByIdDesc(Limit.of(limit))
                : dispatches.findByIdLessThanOrderByIdDesc(beforeId, Limit.of(limit));
        return page.stream().map(DispatchEntity::toDomain).toList();
    }
}
