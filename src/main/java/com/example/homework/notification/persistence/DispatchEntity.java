package com.example.homework.notification.persistence;

import com.example.homework.notification.domain.Dispatch;
import com.example.homework.notification.domain.DispatchStatus;
import com.example.homework.notification.domain.FailureReason;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Generated;
import org.hibernate.annotations.Immutable;
import org.hibernate.generator.EventType;

import java.time.Instant;

@Entity
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Immutable
@Table(name = "notification_dispatch")
class DispatchEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(length = 32, nullable = false, updatable = false)
    private String channel;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "recipient_id", nullable = false, updatable = false)
    private RecipientEntity recipient;

    @Column(columnDefinition = "text", nullable = false, updatable = false)
    private String payload;

    @Column(length = 16, nullable = false, updatable = false)
    @Enumerated(EnumType.STRING)
    private DispatchStatus status;

    @Column(length = 32, updatable = false)
    @Enumerated(EnumType.STRING)
    private FailureReason failureReason;

    @Column(updatable = false)
    private String errorDetail;

    @Column(nullable = false, updatable = false)
    private Instant createdAt;

    @Generated(event = EventType.INSERT)
    @Column(nullable = false, insertable = false, updatable = false)
    private Instant completedAt;

    DispatchEntity(String channel, RecipientEntity recipient, String payload, Instant createdAt, FailureReason reason) {
        this.channel = channel;
        this.recipient = recipient;
        this.payload = payload;
        this.createdAt = createdAt;
        this.status = FailureReason.statusFor(reason);
        this.failureReason = reason;
        // Only allow fixed diagnostics. Never persist provider messages or request data.
        this.errorDetail = reason == FailureReason.CIRCUIT_OPEN ? "Channel recovery pending" : null;
    }

    Dispatch toDomain() {
        return new Dispatch(id, channel, recipient.target(), payload, status, failureReason, createdAt, completedAt);
    }
}
