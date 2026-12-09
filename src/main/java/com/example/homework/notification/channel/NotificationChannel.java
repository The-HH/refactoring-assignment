package com.example.homework.notification.channel;

public interface NotificationChannel {
    void deliver(String target, String payload);
}
