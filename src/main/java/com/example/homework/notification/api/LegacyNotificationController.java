package com.example.homework.notification.api;

import com.example.homework.notification.domain.Dispatch;
import com.example.homework.notification.service.NotificationService;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/legacy/notifications")
public class LegacyNotificationController {

    private final NotificationService service;

    LegacyNotificationController(NotificationService service) {
        this.service = service;
    }

    @PostMapping("/send")
    public LegacyNotificationResponse send(@RequestBody LegacyNotificationRequest request) throws Exception {
        return LegacyNotificationResponse.from(service.send(request.type(), request.target(), request.payload()));
    }

    @GetMapping("/history")
    public List<LegacyNotificationResponse> history() {
        return service.getHistory().stream().map(LegacyNotificationResponse::from).toList();
    }

    @GetMapping("/latest")
    public LegacyNotificationResponse latest() {
        Dispatch latest = service.getLatestState();
        return latest == null ? null : LegacyNotificationResponse.from(latest);
    }
}
