package com.medchain.notification;

import com.medchain.auth.Role;
import com.medchain.auth.User;
import com.medchain.batch.BatchRepository;
import com.medchain.batch.BatchStatus;
import com.medchain.batch.MedicineBatch;
import com.medchain.blockchain.BlockchainEventRepository;
import com.medchain.blockchain.BlockchainProperties;
import com.medchain.recall.RecallAffectedOrg;
import com.medchain.recall.RecallCase;
import com.medchain.recall.RecallCaseRepository;
import com.medchain.transfer.Transfer;
import com.medchain.transfer.TransferRepository;
import com.medchain.transfer.TransferStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class IntelligentAlertScheduler {

    private final BatchRepository batchRepository;
    private final TransferRepository transferRepository;
    private final BlockchainEventRepository blockchainEventRepository;
    private final BlockchainProperties blockchainProperties;
    private final NotificationService notificationService;
    private final RecallCaseRepository recallCaseRepository;

    @Value("${medchain.alerts.expiry-window-days:30}")
    private int expiryWindowDays;

    @Value("${medchain.alerts.pending-transfer-hours:24}")
    private long pendingTransferHours;

    @Value("${medchain.alerts.delayed-transit-hours:72}")
    private long delayedTransitHours;

    @Scheduled(fixedDelayString = "${medchain.alerts.scan-interval-ms:300000}", initialDelay = 60000)
    @Transactional
    public void scheduledSweep() {
        try {
            evaluateSupplyChainAlerts(null);
        } catch (Exception e) {
            log.warn("Intelligent alert background sweep encountered error: {}", e.getMessage());
        }
    }

    @Transactional
    public int evaluateSupplyChainAlerts(User scopedUser) {
        int alertsEvaluated = 0;
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        Instant now = Instant.now();
        UUID scopedOrgId = (scopedUser != null && scopedUser.getRole() != Role.ADMIN && scopedUser.getOrganization() != null)
                ? scopedUser.getOrganization().getId()
                : null;

        List<MedicineBatch> batches = (scopedOrgId != null)
                ? batchRepository.findAllByManufacturerOrCurrentOwnerOrderByCreatedAtDesc(
                        scopedUser.getOrganization(), scopedUser.getOrganization())
                : batchRepository.findAll();

        for (MedicineBatch b : batches) {
            if (b.getStatus() == BatchStatus.RECALLED || b.getExpiryDate() == null) {
                continue;
            }
            long daysRemaining = ChronoUnit.DAYS.between(today, b.getExpiryDate());
            if (daysRemaining < 0) {
                notificationService.notifyWithDedup(
                        "Expired Batch Alert: " + b.getId(),
                        String.format("%s (Batch %s) expired %d day(s) ago on %s. Quarantine immediately.",
                                b.getMedicineName(), b.getId(), Math.abs(daysRemaining), b.getExpiryDate()),
                        Notification.NotificationType.ALREADY_EXPIRED,
                        "CRITICAL",
                        "EXPIRY",
                        "EXPIRY:" + b.getId() + ":EXPIRED:" + b.getCurrentOwner().getId(),
                        "/app/batches/" + b.getId(),
                        "BATCH",
                        b.getId(),
                        null,
                        b.getCurrentOwner(),
                        null
                );
                alertsEvaluated++;
            } else if (daysRemaining <= 1) {
                notificationService.notifyWithDedup(
                        "Critical Expiry (<24h): " + b.getId(),
                        String.format("%s (Batch %s) expires within 24 hours (%s). Prioritize dispensing or quarantine.",
                                b.getMedicineName(), b.getId(), b.getExpiryDate()),
                        Notification.NotificationType.EXPIRING_24H,
                        "CRITICAL",
                        "EXPIRY",
                        "EXPIRY:" + b.getId() + ":24H:" + b.getCurrentOwner().getId(),
                        "/app/batches/" + b.getId(),
                        "BATCH",
                        b.getId(),
                        null,
                        b.getCurrentOwner(),
                        null
                );
                alertsEvaluated++;
            } else if (daysRemaining <= 7) {
                notificationService.notifyWithDedup(
                        "Urgent Expiry (7 Days): " + b.getId(),
                        String.format("%s (Batch %s) expires in %d day(s) on %s.",
                                b.getMedicineName(), b.getId(), daysRemaining, b.getExpiryDate()),
                        Notification.NotificationType.EXPIRING_7D,
                        "HIGH",
                        "EXPIRY",
                        "EXPIRY:" + b.getId() + ":7D:" + b.getCurrentOwner().getId(),
                        "/app/batches/" + b.getId(),
                        "BATCH",
                        b.getId(),
                        null,
                        b.getCurrentOwner(),
                        null
                );
                alertsEvaluated++;
            } else if (daysRemaining <= expiryWindowDays) {
                notificationService.notifyWithDedup(
                        "Upcoming Expiry (" + expiryWindowDays + " Days): " + b.getId(),
                        String.format("%s (Batch %s) expires in %d day(s) on %s.",
                                b.getMedicineName(), b.getId(), daysRemaining, b.getExpiryDate()),
                        Notification.NotificationType.EXPIRING_30D,
                        "MEDIUM",
                        "EXPIRY",
                        "EXPIRY:" + b.getId() + ":30D:" + b.getCurrentOwner().getId(),
                        "/app/batches/" + b.getId(),
                        "BATCH",
                        b.getId(),
                        null,
                        b.getCurrentOwner(),
                        null
                );
                alertsEvaluated++;
            }

            if (blockchainProperties != null && blockchainProperties.enabled()) {
                boolean hasOnChainProof = !blockchainEventRepository.findAllByBatchOrderByTimestampAsc(b).isEmpty();
                if (!hasOnChainProof && Duration.between(b.getCreatedAt(), now).toMinutes() >= 10) {
                    notificationService.notifyWithDedup(
                            "Missing Blockchain Confirmation: " + b.getId(),
                            "Batch " + b.getId() + " has no confirmed on-chain transaction receipt yet.",
                            Notification.NotificationType.MISSING_BLOCKCHAIN,
                            "MEDIUM",
                            "SUPPLY_CHAIN",
                            "MISSING_BC:" + b.getId() + ":" + b.getManufacturer().getId(),
                            "/app/blockchain",
                            "BATCH",
                            b.getId(),
                            null,
                            b.getManufacturer(),
                            null
                    );
                    alertsEvaluated++;
                }
            }
        }

        List<Transfer> transfers = (scopedOrgId != null)
                ? transferRepository.findAllByFromOrgOrToOrgOrderByInitiatedAtDesc(
                        scopedUser.getOrganization(), scopedUser.getOrganization())
                : transferRepository.findAll();

        for (Transfer t : transfers) {
            if (t.getStatus() == TransferStatus.INITIATED) {
                long hoursPending = Duration.between(t.getInitiatedAt(), now).toHours();
                if (hoursPending >= pendingTransferHours) {
                    notificationService.notifyWithDedup(
                            "Stalled Pending Shipment: " + t.getShipmentNumber(),
                            String.format("Shipment %s (%s) has remained INITIATED without dispatch for %d hours.",
                                    t.getShipmentNumber(), t.getBatch().getId(), hoursPending),
                            Notification.NotificationType.PENDING_TRANSFER,
                            "MEDIUM",
                            "SUPPLY_CHAIN",
                            "PENDING_TX:" + t.getId() + ":" + t.getFromOrg().getId(),
                            "/app/transfers/" + t.getId(),
                            "SHIPMENT",
                            t.getId().toString(),
                            null,
                            t.getFromOrg(),
                            null
                    );
                    alertsEvaluated++;
                }
            } else if (t.getStatus() == TransferStatus.IN_TRANSIT) {
                Instant referenceStart = t.getStartedAt() != null ? t.getStartedAt() : t.getInitiatedAt();
                long hoursTransit = Duration.between(referenceStart, now).toHours();
                boolean pastExpected = t.getExpectedDeliveryAt() != null && now.isAfter(t.getExpectedDeliveryAt());
                if (pastExpected || hoursTransit >= delayedTransitHours) {
                    notificationService.notifyWithDedup(
                            "Delayed Shipment: " + t.getShipmentNumber(),
                            String.format("Shipment %s (%s -> %s) is delayed (%d hours in transit).",
                                    t.getShipmentNumber(), t.getFromOrg().getName(), t.getToOrg().getName(), hoursTransit),
                            Notification.NotificationType.DELAYED_TRANSFER,
                            "HIGH",
                            "SUPPLY_CHAIN",
                            "DELAYED_TX:" + t.getId() + ":" + t.getToOrg().getId(),
                            "/app/transfers/" + t.getId(),
                            "SHIPMENT",
                            t.getId().toString(),
                            null,
                            t.getToOrg(),
                            null
                    );
                    alertsEvaluated++;
                }
            }
        }

        if (recallCaseRepository != null) {
            for (RecallCase rc : recallCaseRepository.findAllByOrderByCreatedAtDesc()) {
                if ("CLOSED".equals(rc.getStatus()) || "RECOVERED".equals(rc.getStatus())) {
                    continue;
                }
                if (Duration.between(rc.getCreatedAt(), now).toHours() >= 24) {
                    for (RecallAffectedOrg affected : rc.getAffectedOrganizations()) {
                        if (!affected.isAcknowledged() && (scopedOrgId == null || scopedOrgId.equals(affected.getOrganization().getId()))) {
                            notificationService.notifyWithDedup(
                                    "Recall Action Overdue: " + rc.getId(),
                                    String.format("Recall %s for %s (%s) has not been acknowledged within 24 hours.",
                                            rc.getId(), rc.getMedicineName(), rc.getBatch().getId()),
                                    Notification.NotificationType.RECALL_ACTION_OVERDUE,
                                    "HIGH",
                                    "RECALL",
                                    "RECALL_OVERDUE:" + rc.getId() + ":" + affected.getOrganization().getId(),
                                    "/app/recalls",
                                    "RECALL",
                                    rc.getId(),
                                    null,
                                    affected.getOrganization(),
                                    null
                            );
                            alertsEvaluated++;
                        }
                    }
                }
            }
        }

        return alertsEvaluated;
    }
}
