package com.example.homework.notification.persistence;

import com.example.homework.notification.domain.DeliveryResult;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "recipient_channel_state")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RecipientChannelStateEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "recipient_id", nullable = false, updatable = false)
    private RecipientEntity recipient;

    @Column(nullable = false, updatable = false, length = 32)
    private String channel;

    private int consecutiveFailures;
    private boolean suppressed;

    RecipientChannelStateEntity(RecipientEntity recipient, String channel) {
        this.recipient = recipient;
        this.channel = channel;
    }

    public boolean suppressed() {
        return suppressed;
    }

    public void record(DeliveryResult result, int threshold) {
        if (suppressed) {
            return;
        }
        switch (result) {
            case SUCCESS -> consecutiveFailures = 0;
            case TARGET_FAILURE -> suppressed = ++consecutiveFailures >= threshold;
            case CHANNEL_FAILURE, UNKNOWN_FAILURE -> { }
        }
    }
}
