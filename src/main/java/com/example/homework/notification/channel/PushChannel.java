package com.example.homework.notification.channel;

import org.springframework.stereotype.Component;

@Component
public class PushChannel implements NotificationChannel {
    @Override
    public void deliver(String target, String payload) {
        // Simulates successful delivery.
    }
}
