package com.medchain.notification;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Builder;
import lombok.Getter;

import java.time.Instant;
import java.util.UUID;

@Getter
@Builder
public class NotificationResponse {
    private UUID id;
    private String title;
    private String message;
    private String notificationType;
    private String severity;
    private String category;
    private String status;
    private String referenceType;
    private String referenceId;
    private String actionUrl;
    private int occurrenceCount;

    @JsonProperty("isRead")
    private boolean isRead;
    private Instant lastOccurredAt;
    private Instant acknowledgedAt;
    private Instant resolvedAt;
    private Instant createdAt;

    public static NotificationResponse from(Notification n) {
        return NotificationResponse.builder()
                .id(n.getId())
                .title(n.getTitle())
                .message(n.getMessage())
                .notificationType(n.getNotificationType().name())
                .severity(n.getSeverity() != null ? n.getSeverity() : "MEDIUM")
                .category(n.getCategory() != null ? n.getCategory() : inferCategory(n.getNotificationType()))
                .status(n.getStatus() != null ? n.getStatus() : "ACTIVE")
                .referenceType(n.getReferenceType())
                .referenceId(n.getReferenceId())
                .actionUrl(n.getActionUrl())
                .occurrenceCount(n.getOccurrenceCount() != null ? n.getOccurrenceCount() : 1)
                .isRead(n.isRead())
                .lastOccurredAt(n.getLastOccurredAt() != null ? n.getLastOccurredAt() : n.getCreatedAt())
                .acknowledgedAt(n.getAcknowledgedAt())
                .resolvedAt(n.getResolvedAt())
                .createdAt(n.getCreatedAt())
                .build();
    }

    public static String inferCategory(Notification.NotificationType type) {
        if (type == null) return "SUPPLY_CHAIN";
        return switch (type) {
            case COLD_CHAIN_ALERT, HUMIDITY_ALERT -> "COLD_CHAIN";
            case EXPIRY_WARNING, EXPIRING_30D, EXPIRING_7D, EXPIRING_24H, ALREADY_EXPIRED -> "EXPIRY";
            case RECALL_ALERT, RECALL_ACTION_OVERDUE -> "RECALL";
            case HIGH_RISK_BATCH, FRAUD_ANOMALY, PREDICTED_SHORTAGE, OVERSTOCK_WARNING -> "AI_RISK";
            default -> "SUPPLY_CHAIN";
        };
    }
}
