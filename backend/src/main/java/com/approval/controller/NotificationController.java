package com.approval.controller;

import com.approval.config.ApiPaths;
import com.approval.dto.response.NotificationFeedResponse;
import com.approval.dto.response.NotificationResponse;
import com.approval.service.NotificationService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping({ApiPaths.API_LEGACY + "/notifications", ApiPaths.API_V1 + "/notifications"})
public class NotificationController {

    private final NotificationService notificationSvc;

    public NotificationController(NotificationService notificationSvc) {
        this.notificationSvc = notificationSvc;
    }

    @GetMapping
    public ResponseEntity<NotificationFeedResponse> getMyNotifications() {
        return ResponseEntity.ok(notificationSvc.getMyNotifications());
    }

    @PatchMapping("/{notificationId}/read")
    public ResponseEntity<NotificationResponse> markRead(@PathVariable Long notificationId) {
        return ResponseEntity.ok(notificationSvc.markNotificationRead(notificationId));
    }

    @PostMapping("/read-all")
    public ResponseEntity<NotificationFeedResponse> markAllRead() {
        return ResponseEntity.ok(notificationSvc.markAllMyNotificationsRead());
    }
}
