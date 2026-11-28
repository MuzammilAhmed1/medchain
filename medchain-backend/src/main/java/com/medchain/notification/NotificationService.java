package com.medchain.notification;

import com.medchain.auth.Role;
import com.medchain.auth.User;
import com.medchain.common.exception.BadRequestException;
import com.medchain.common.exception.ForbiddenActionException;
import com.medchain.common.exception.ResourceNotFoundException;
import com.medchain.events.SseService;
import com.medchain.org.Organization;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class NotificationService {

    private static final Duration DEFAULT_DEDUP_COOLDOWN = Duration.ofMinutes(30);

    private final NotificationRepository notificationRepository;
    private final SseService sseService;

    @Transactional
    public Notification notify(
            String title,
            String message,
            Notification.NotificationType type,
            String refType,
            String refId,
            User user,
            Organization org,
            Role role
    ) {
        String severity = inferDefaultSeverity(type);
        String category = NotificationResponse.inferCategory(type);
        String orgPart = org != null ? org.getId().toString() : (user != null ? user.getId().toString() : "GLOBAL");
        String dedupKey = type.name() + ":" + (refId != null ? refId : title) + ":" + orgPart;
        String actionUrl = inferActionUrl(refType, refId, type);

        return notifyWithDedup(
                title, message, type, severity, category, dedupKey, actionUrl,
                refType, refId, user, org, role
        );
    }

    @Transactional
    public Notification notifyWithDedup(
            String title,
            String message,
            Notification.NotificationType type,
            String severity,
            String category,
            String dedupKey,
            String actionUrl,
            String refType,
            String refId,
            User user,
            Organization org,
            Role role
    ) {
        Instant now = Instant.now();
        String safeSeverity = severity != null ? severity : inferDefaultSeverity(type);
        String safeCategory = category != null ? category : NotificationResponse.inferCategory(type);
        String safeActionUrl = actionUrl != null ? actionUrl : inferActionUrl(refType, refId, type);

        if (dedupKey != null && !dedupKey.isBlank()) {
            Optional<Notification> existingOpt =
                    notificationRepository.findFirstByDedupKeyAndStatusNotOrderByCreatedAtDesc(dedupKey, "RESOLVED");
            if (existingOpt.isPresent()) {
                Notification existing = existingOpt.get();
                Instant lastTouch = existing.getLastOccurredAt() != null ? existing.getLastOccurredAt() : existing.getCreatedAt();
                boolean withinCooldown = Duration.between(lastTouch, now).compareTo(DEFAULT_DEDUP_COOLDOWN) < 0;
                boolean isActive = !"ACKNOWLEDGED".equalsIgnoreCase(existing.getStatus());

                if (isActive || withinCooldown) {
                    int nextCount = (existing.getOccurrenceCount() != null ? existing.getOccurrenceCount() : 1) + 1;
                    existing.setOccurrenceCount(nextCount);
                    existing.setLastOccurredAt(now);
                    existing.setTitle(title);
                    existing.setMessage(message);
                    if (severityRank(safeSeverity) > severityRank(existing.getSeverity())) {
                        existing.setSeverity(safeSeverity);
                        existing.setStatus("ACTIVE");
                        existing.setRead(false);
                    }
                    Notification updated = notificationRepository.save(existing);
                    log.debug("Deduplicated notification [{}] count={}", dedupKey, nextCount);
                    sseService.broadcast("NOTIFICATION_UPDATED", NotificationResponse.from(updated));
                    return updated;
                }
            }
        }

        Notification notification = Notification.builder()
                .title(title)
                .message(message)
                .notificationType(type)
                .severity(safeSeverity)
                .category(safeCategory)
                .status("ACTIVE")
                .dedupKey(dedupKey)
                .occurrenceCount(1)
                .lastOccurredAt(now)
                .actionUrl(safeActionUrl)
                .referenceType(refType)
                .referenceId(refId)
                .user(user)
                .organization(org)
                .targetRole(role)
                .build();

        Notification saved = notificationRepository.save(notification);
        log.info("Created notification: [{} / {}] {}", safeCategory, safeSeverity, title);

        sseService.broadcast("NOTIFICATION", NotificationResponse.from(saved));
        return saved;
    }

    @Transactional(readOnly = true)
    public Page<NotificationResponse> getNotificationsForUser(User user, Pageable pageable) {
        return getNotificationsForUser(user, null, null, null, false, null, pageable);
    }

    @Transactional(readOnly = true)
    public Page<NotificationResponse> getNotificationsForUser(
            User user,
            String category,
            String severity,
            String status,
            boolean unreadOnly,
            String search,
            Pageable pageable
    ) {
        UUID orgId = (user.getOrganization() != null) ? user.getOrganization().getId() : null;
        Page<Notification> base = user.getRole() == Role.ADMIN
                ? notificationRepository.findAllByOrderByCreatedAtDesc(Pageable.unpaged())
                : notificationRepository.findAuthorizedNotifications(
                        user.getId(), orgId, user.getRole(), Pageable.unpaged());

        String catFilter = category != null && !category.isBlank() && !"ALL".equalsIgnoreCase(category) ? category.trim().toUpperCase() : null;
        String sevFilter = severity != null && !severity.isBlank() && !"ALL".equalsIgnoreCase(severity) ? severity.trim().toUpperCase() : null;
        String statusFilter = status != null && !status.isBlank() && !"ALL".equalsIgnoreCase(status) ? status.trim().toUpperCase() : null;
        String qFilter = search != null && !search.isBlank() ? search.trim().toLowerCase() : null;

        List<NotificationResponse> filtered = base.getContent().stream()
                .map(NotificationResponse::from)
                .filter(n -> !unreadOnly || !n.isRead())
                .filter(n -> catFilter == null || catFilter.equalsIgnoreCase(n.getCategory()))
                .filter(n -> sevFilter == null || sevFilter.equalsIgnoreCase(n.getSeverity()))
                .filter(n -> statusFilter == null || statusFilter.equalsIgnoreCase(n.getStatus()))
                .filter(n -> qFilter == null
                        || (n.getTitle() != null && n.getTitle().toLowerCase().contains(qFilter))
                        || (n.getMessage() != null && n.getMessage().toLowerCase().contains(qFilter))
                        || (n.getReferenceId() != null && n.getReferenceId().toLowerCase().contains(qFilter)))
                .toList();

        if (pageable.isUnpaged()) {
            return new PageImpl<>(filtered);
        }
        int start = (int) pageable.getOffset();
        if (start >= filtered.size()) {
            return new PageImpl<>(List.of(), pageable, filtered.size());
        }
        int end = Math.min(start + pageable.getPageSize(), filtered.size());
        return new PageImpl<>(filtered.subList(start, end), pageable, filtered.size());
    }

    @Transactional(readOnly = true)
    public long getUnreadCount(User user) {
        if (user.getRole() == Role.ADMIN) {
            return notificationRepository.countByIsReadFalse();
        }
        UUID orgId = (user.getOrganization() != null) ? user.getOrganization().getId() : null;
        return notificationRepository.countUnread(user.getId(), orgId, user.getRole());
    }

    @Transactional
    public void markAsRead(UUID id) {
        markAsRead(id, null);
    }

    @Transactional
    public void markAsRead(UUID id, User user) {
        notificationRepository.findById(id).ifPresent(n -> {
            ensureNotificationAccess(n, user);
            n.setRead(true);
            notificationRepository.save(n);
        });
    }

    @Transactional
    public NotificationResponse updateStatus(UUID id, String nextStatus, User user) {
        Notification n = notificationRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Notification", "id", id.toString()));
        ensureNotificationAccess(n, user);

        String normalized = nextStatus != null ? nextStatus.trim().toUpperCase() : "";
        if (!List.of("ACTIVE", "ACKNOWLEDGED", "RESOLVED").contains(normalized)) {
            throw new BadRequestException("Notification status must be ACTIVE, ACKNOWLEDGED, or RESOLVED.");
        }

        n.setStatus(normalized);
        Instant now = Instant.now();
        if ("ACKNOWLEDGED".equals(normalized)) {
            n.setAcknowledgedAt(now);
            n.setRead(true);
        } else if ("RESOLVED".equals(normalized)) {
            n.setResolvedAt(now);
            n.setRead(true);
        }
        Notification saved = notificationRepository.save(n);
        NotificationResponse response = NotificationResponse.from(saved);
        sseService.broadcast("NOTIFICATION_UPDATED", response);
        return response;
    }

    @Transactional
    public void markAllAsRead(User user) {
        UUID orgId = (user.getOrganization() != null) ? user.getOrganization().getId() : null;
        Page<Notification> page = notificationRepository.findAuthorizedNotifications(
                user.getId(), orgId, user.getRole(), Pageable.unpaged());
        page.getContent().forEach(n -> {
            if (!n.isRead()) {
                n.setRead(true);
                notificationRepository.save(n);
            }
        });
    }

    private void ensureNotificationAccess(Notification n, User user) {
        if (user == null || user.getRole() == Role.ADMIN) {
            return;
        }
        boolean matchesUser = n.getUser() != null && n.getUser().getId().equals(user.getId());
        boolean matchesOrg = n.getOrganization() != null && user.getOrganization() != null
                && n.getOrganization().getId().equals(user.getOrganization().getId());
        boolean matchesUnownedRole = n.getOrganization() == null
                && n.getTargetRole() != null
                && n.getTargetRole() == user.getRole();
        if (!matchesUser && !matchesOrg && !matchesUnownedRole) {
            throw new ForbiddenActionException("You are not authorized to modify this notification.");
        }
    }

    private String inferDefaultSeverity(Notification.NotificationType type) {
        if (type == null) return "MEDIUM";
        return switch (type) {
            case RECALL_ALERT, ALREADY_EXPIRED, EXPIRING_24H -> "CRITICAL";
            case COLD_CHAIN_ALERT, HIGH_RISK_BATCH, FRAUD_ANOMALY, EXPIRING_7D, DELAYED_TRANSFER, RECALL_ACTION_OVERDUE -> "HIGH";
            case HUMIDITY_ALERT, PREDICTED_SHORTAGE, EXPIRY_WARNING, EXPIRING_30D, PENDING_TRANSFER, OVERSTOCK_WARNING, MISSING_BLOCKCHAIN -> "MEDIUM";
            default -> "INFO";
        };
    }

    private String inferActionUrl(String refType, String refId, Notification.NotificationType type) {
        if (type == Notification.NotificationType.RECALL_ALERT || type == Notification.NotificationType.RECALL_ACTION_OVERDUE) {
            return "/app/recalls";
        }
        if ("BATCH".equalsIgnoreCase(refType) && refId != null) {
            return type == Notification.NotificationType.COLD_CHAIN_ALERT || type == Notification.NotificationType.HUMIDITY_ALERT
                    ? "/app/cold-chain"
                    : "/app/batches/" + refId;
        }
        if ("SHIPMENT".equalsIgnoreCase(refType) && refId != null) {
            return "/app/transfers/" + refId;
        }
        if (type == Notification.NotificationType.PREDICTED_SHORTAGE || type == Notification.NotificationType.OVERSTOCK_WARNING) {
            return "/app/forecasts";
        }
        return "/app/notifications";
    }

    private int severityRank(String sev) {
        if (sev == null) return 0;
        return switch (sev.toUpperCase()) {
            case "CRITICAL" -> 4;
            case "HIGH" -> 3;
            case "MEDIUM" -> 2;
            case "LOW" -> 1;
            default -> 0;
        };
    }
}
