package com.example.homework.notification.service;

import com.example.homework.notification.channel.ChannelRegistry;
import com.example.homework.notification.channel.RegisteredChannel;
import com.example.homework.notification.config.DispatchProperties;
import com.example.homework.notification.domain.Dispatch;
import com.example.homework.notification.persistence.DispatchPersistence;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@RequiredArgsConstructor(access = AccessLevel.PACKAGE)
public class DispatchService {
    private final DispatchPersistence persistence;
    private final ChannelRegistry channels;
    private final DispatchAttemptService attempts;
    private final DispatchProperties properties;

    public Dispatch send(String channelName, String target, String payload) {
        RegisteredChannel channel = channels.find(channelName)
                .orElseThrow(() -> new DispatchException(ErrorCode.UNSUPPORTED_CHANNEL));
        return attempts.send(channel, target, payload);
    }

    public List<Dispatch> findRecentDispatches() {
        return findRecentDispatches((Long) null);
    }

    public List<Dispatch> findRecentDispatches(Long beforeId) {
        return findRecentDispatches(properties.history().defaultLimit(), beforeId);
    }

    public List<Dispatch> findRecentDispatches(int limit) {
        return persistence.findRecentDispatches(limit);
    }

    public List<Dispatch> findRecentDispatches(int limit, Long beforeId) {
        return persistence.findRecentDispatches(limit, beforeId);
    }

    public Dispatch findDispatch(long id) {
        return persistence.findDispatch(id)
                .orElseThrow(() -> new DispatchException(ErrorCode.DISPATCH_NOT_FOUND));
    }
}
