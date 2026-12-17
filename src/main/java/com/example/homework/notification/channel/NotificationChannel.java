package com.example.homework.notification.channel;

import com.example.homework.notification.domain.DeliveryResult;

@FunctionalInterface
public interface NotificationChannel {
    DeliveryResult deliver(String target, String payload);
}
