package com.medchain.notification;

import com.medchain.auth.Role;
import com.medchain.auth.User;
import com.medchain.org.Organization;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "notifications", indexes = {
        @Index(name = "idx_notif_user", columnList = "user_id"),
        @Index(name = "idx_notif_org", columnList = "organization_id"),
        @Index(name = "idx_notif_created", columnList = "created_at"),
        @Index(name = "idx_notif_dedup", columnList = "dedup_key")
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Notification {

    @Id
    @GeneratedValue
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "user_id")
    private User user;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "organization_id")
    private Organization organization;

    @Enumerated(EnumType.STRING)
    @Column
    private Role targetRole;

    @Column(nullable = false)
    private String title;

    @Column(nullable = false, length = 1000)
    private String message;

    @Enumerated(EnumType.STRING)
    @Column(name = "notification_type", nullable = false)
    private NotificationType notificationType;

    @Column(name = "severity")
    @Builder.Default
    private String severity = "MEDIUM";

    @Column(name = "category")
    private String category;

    @Column(name = "status")
    @Builder.Default
    private String status = "ACTIVE";

    @Column(name = "dedup_key")
    private String dedupKey;

    @Column(name = "occurrence_count")
    @Builder.Default
    private Integer occurrenceCount = 1;

    @Column(name = "last_occurred_at")
    private Instant lastOccurredAt;

    @Column(name = "acknowledged_at")
    private Instant acknowledgedAt;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    @Column(name = "action_url")
    private String actionUrl;

    @Column(name = "reference_type")
    private String referenceType;

    @Column(name = "reference_id")
    private String referenceId;

    @Column(name = "is_read", nullable = false)
    @Builder.Default
    private boolean isRead = false;

    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private Instant createdAt = Instant.now();

    public enum NotificationType {
        HIGH_RISK_BATCH,
        COLD_CHAIN_ALERT,
        HUMIDITY_ALERT,
        FRAUD_ANOMALY,
        PREDICTED_SHORTAGE,
        OVERSTOCK_WARNING,
        EXPIRY_WARNING,
        EXPIRING_30D,
        EXPIRING_7D,
        EXPIRING_24H,
        ALREADY_EXPIRED,
        TRANSFER_EVENT,
        DELAYED_TRANSFER,
        PENDING_TRANSFER,
        MISSING_BLOCKCHAIN,
        RECALL_ALERT,
        RECALL_ACTION_OVERDUE,
        BLOCKCHAIN_EVENT
    }
}
