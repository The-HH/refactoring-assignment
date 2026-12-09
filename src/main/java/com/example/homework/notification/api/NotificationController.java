package com.example.homework.notification.api;

import com.example.homework.notification.domain.Dispatch;
import com.example.homework.notification.service.NotificationService;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/legacy/notifications")
public class NotificationController {

    private final NotificationService service;

    NotificationController(NotificationService service) {
        this.service = service;
    }

    @PostMapping("/send")
    public DispatchResponse send(@RequestBody CreateDispatchRequest request) {
        return DispatchResponse.from(service.send(request.type(), request.target(), request.payload()));
    }

    @PatchMapping("/{id}")
    public DispatchResponse update(@PathVariable("id") long id, @RequestBody UpdateDispatchRequest request) {
        return DispatchResponse.from(service.updatePayload(id, request.payload()));
    }

    @GetMapping("/history")
    public List<DispatchResponse> history() {
        return service.getHistory().stream().map(DispatchResponse::from).toList();
    }

    @GetMapping("/latest")
    public DispatchResponse latest() {
        Dispatch latest = service.findLatestDispatch();
        return latest == null ? null : DispatchResponse.from(latest);
    }
}
