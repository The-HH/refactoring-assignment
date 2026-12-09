package com.example.homework.notification.channel;

import org.springframework.stereotype.Component;

@Component
public class EmailChannel implements NotificationChannel {
    @Override
    public void deliver(String target, String payload) {
        if (target.contains("error")) {
            throw new RuntimeException("SMTP Timeout");
        }
        System.out.println("[EMAIL] " + target + " -> " + payload);
    }
}
