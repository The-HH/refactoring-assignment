package com.example.homework.notification.channel;

import com.example.homework.notification.config.DispatchProperties.ChannelSettings;

@FunctionalInterface
public interface ChannelFactory {
    NotificationChannel create(ChannelSettings settings);
}
