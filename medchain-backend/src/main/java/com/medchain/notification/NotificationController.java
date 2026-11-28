package com.medchain.notification;

import com.medchain.auth.User;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/notifications")
@RequiredArgsConstructor
public class NotificationController {

    private final NotificationService notificationService;
    private final IntelligentAlertScheduler alertScheduler;

    @GetMapping
    public ResponseEntity<Page<NotificationResponse>> listNotifications(
            @AuthenticationPrincipal User user,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String severity,
            @RequestParam(required = false) String status,
            @RequestParam(required = false, defaultValue = "false") boolean unreadOnly,
            @RequestParam(required = false) String q,
            @PageableDefault(size = 50) Pageable pageable
    ) {
        return ResponseEntity.ok(
                notificationService.getNotificationsForUser(user, category, severity, status, unreadOnly, q, pageable)
        );
    }

    @GetMapping("/unread-count")
    public ResponseEntity<Map<String, Long>> getUnreadCount(@AuthenticationPrincipal User user) {
        long count = notificationService.getUnreadCount(user);
        return ResponseEntity.ok(Map.of("unreadCount", count));
    }

    @PatchMapping("/{id}/read")
    public ResponseEntity<Void> markAsRead(
            @PathVariable UUID id,
            @AuthenticationPrincipal User user
    ) {
        notificationService.markAsRead(id, user);
        return ResponseEntity.noContent().build();
    }

    @PatchMapping("/{id}/acknowledge")
    public ResponseEntity<NotificationResponse> acknowledge(
            @PathVariable UUID id,
            @AuthenticationPrincipal User user
    ) {
        return ResponseEntity.ok(notificationService.updateStatus(id, "ACKNOWLEDGED", user));
    }

    @PatchMapping("/{id}/resolve")
    public ResponseEntity<NotificationResponse> resolve(
            @PathVariable UUID id,
            @AuthenticationPrincipal User user
    ) {
        return ResponseEntity.ok(notificationService.updateStatus(id, "RESOLVED", user));
    }

    @PostMapping("/read-all")
    public ResponseEntity<Void> markAllAsRead(@AuthenticationPrincipal User user) {
        notificationService.markAllAsRead(user);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/evaluate")
    public ResponseEntity<Map<String, Object>> triggerAlertEvaluation(@AuthenticationPrincipal User user) {
        int evaluated = alertScheduler.evaluateSupplyChainAlerts(user);
        return ResponseEntity.ok(Map.of(
                "evaluated", evaluated,
                "message", "Intelligent alert sweep completed."
        ));
    }
}
