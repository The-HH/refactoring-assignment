package com.example.homework.notification.channel;

import org.springframework.stereotype.Component;

@Component
public class SmsChannel implements NotificationChannel {
    @Override
    public void deliver(String target, String payload) {
        System.out.println("[SMS] " + target + " -> " + payload);
    }
}
