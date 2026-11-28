package com.medchain.recall;

import com.medchain.audit.AuditEventService;
import com.medchain.audit.AuditEventType;
import com.medchain.auth.Role;
import com.medchain.auth.User;
import com.medchain.batch.BatchRepository;
import com.medchain.batch.BatchStatus;
import com.medchain.batch.MedicineBatch;
import com.medchain.blockchain.BlockchainClient;
import com.medchain.blockchain.BlockchainEvent;
import com.medchain.blockchain.BlockchainProperties;
import com.medchain.common.exception.BadRequestException;
import com.medchain.common.exception.ForbiddenActionException;
import com.medchain.common.exception.ResourceNotFoundException;
import com.medchain.events.SseService;
import com.medchain.notification.Notification;
import com.medchain.notification.NotificationService;
import com.medchain.org.Organization;
import com.medchain.recall.dto.InitiateRecallRequest;
import com.medchain.recall.dto.RecallResponse;
import com.medchain.recall.dto.RecallSummaryDto;
import com.medchain.recall.dto.UpdateRecoveryRequest;
import com.medchain.transfer.Transfer;
import com.medchain.transfer.TransferRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.*;

@Service
@RequiredArgsConstructor
@Slf4j
public class RecallService {

    private static final Set<String> VALID_SEVERITIES = Set.of("LOW", "MEDIUM", "HIGH", "CRITICAL");

    private final RecallCaseRepository recallCaseRepository;
    private final RecallAffectedOrgRepository affectedOrgRepository;
    private final BatchRepository batchRepository;
    private final TransferRepository transferRepository;
    private final AuditEventService auditEventService;
    private final BlockchainClient blockchainClient;
    private final BlockchainProperties blockchainProperties;
    private final NotificationService notificationService;
    private final SseService sseService;

    @Transactional
    public RecallResponse initiateRecall(InitiateRecallRequest req, User currentUser) {
        if (currentUser == null || currentUser.getOrganization() == null) {
            throw new ForbiddenActionException("Authenticated organization is required to initiate a recall.");
        }

        MedicineBatch batch = batchRepository.findById(req.getBatchId().trim())
                .orElseThrow(() -> new ResourceNotFoundException("MedicineBatch", "id", req.getBatchId()));

        boolean isOriginManufacturer = batch.getManufacturer().getId().equals(currentUser.getOrganization().getId())
                && currentUser.getRole() == Role.MANUFACTURER;
        boolean isAdmin = currentUser.getRole() == Role.ADMIN;

        if (!isOriginManufacturer && !isAdmin) {
            throw new ForbiddenActionException("Only the originating manufacturer or system ADMIN can initiate a recall.");
        }

        if (batch.getStatus() == BatchStatus.RECALLED || recallCaseRepository.existsByBatchId(batch.getId())) {
            throw new BadRequestException("Batch " + batch.getId() + " already has an active recall.");
        }

        String severity = normalizeSeverity(req.getSeverity());
        String recallId = generateRecallId();
        Instant now = Instant.now();

        List<Transfer> transfers = transferRepository.findAllByBatchOrderByInitiatedAtAsc(batch);
        boolean wasDistributed = !transfers.isEmpty() || !batch.getCurrentOwner().getId().equals(batch.getManufacturer().getId());
        int distributedQty = wasDistributed ? batch.getQuantity() : 0;

        batch.setStatus(BatchStatus.RECALLED);
        batch.setUpdatedAt(now);
        batchRepository.save(batch);

        auditEventService.record(batch, AuditEventType.RECALL_CREATED,
                currentUser.getName(), currentUser.getOrganization().getName(),
                "Smart Recall " + recallId + " initiated (" + severity + "): " + req.getReason());

        String blockchainStatus;
        String txHash = null;
        if (blockchainProperties != null && !blockchainProperties.enabled()) {
            blockchainStatus = "DISABLED";
        } else {
            try {
                Optional<BlockchainEvent> evOpt = blockchainClient.recordRecalled(batch);
                if (evOpt.isPresent()) {
                    blockchainStatus = "CONFIRMED";
                    txHash = evOpt.get().getTxHash();
                    auditEventService.record(batch, AuditEventType.BLOCKCHAIN_RECORDED,
                            "Relayer", "Blockchain",
                            "Recorded RECALLED on-chain (tx: " + txHash + ")");
                } else {
                    blockchainStatus = "FAILED";
                }
            } catch (Exception e) {
                log.warn("On-chain recall transaction failed for batch {}: {}", batch.getId(), e.getMessage());
                blockchainStatus = "FAILED";
            }
        }

        RecallCase recallCase = RecallCase.builder()
                .id(recallId)
                .batch(batch)
                .medicineName(batch.getMedicineName())
                .initiatingOrg(currentUser.getOrganization())
                .initiatedBy(currentUser)
                .reason(req.getReason().trim())
                .description(req.getDescription() != null ? req.getDescription().trim() : req.getReason().trim())
                .requiredAction(req.getRequiredAction() != null && !req.getRequiredAction().isBlank()
                        ? req.getRequiredAction().trim()
                        : "Quarantine immediately, halt further transfers/dispensing, and confirm stock recovery.")
                .severity(severity)
                .status("INITIATED")
                .totalQuantity(batch.getQuantity())
                .distributedQuantity(distributedQty)
                .recoveredQuantity(0)
                .disposedQuantity(0)
                .blockchainStatus(blockchainStatus)
                .blockchainTxHash(txHash)
                .createdAt(now)
                .updatedAt(now)
                .build();

        // Automatically detect all affected organizations across custody chain
        Map<UUID, RecallAffectedOrg> orgMap = new LinkedHashMap<>();
        registerAffectedOrg(orgMap, recallCase, batch.getManufacturer(), "MANUFACTURER",
                batch.getCurrentOwner().getId().equals(batch.getManufacturer().getId()) ? batch.getQuantity() : 0, now);

        for (Transfer t : transfers) {
            registerAffectedOrg(orgMap, recallCase, t.getFromOrg(),
                    t.getFromOrg().getType().name(), 0, now);
            registerAffectedOrg(orgMap, recallCase, t.getToOrg(),
                    t.getToOrg().getType().name(),
                    batch.getCurrentOwner().getId().equals(t.getToOrg().getId()) ? batch.getQuantity() : 0, now);
        }

        registerAffectedOrg(orgMap, recallCase, batch.getCurrentOwner(),
                batch.getCurrentOwner().getType().name(), batch.getQuantity(), now);

        recallCase.getAffectedOrganizations().addAll(orgMap.values());
        recallCase.setStatus("NOTIFICATIONS_SENT");
        RecallCase saved = recallCaseRepository.save(recallCase);

        for (RecallAffectedOrg affected : saved.getAffectedOrganizations()) {
            notificationService.notifyWithDedup(
                    "RECALL ALERT (" + severity + "): " + batch.getMedicineName() + " [" + batch.getId() + "]",
                    String.format("Recall %s issued by %s. Reason: %s. Required action: %s",
                            recallId, currentUser.getOrganization().getName(), saved.getReason(), saved.getRequiredAction()),
                    Notification.NotificationType.RECALL_ALERT,
                    severity,
                    "RECALL",
                    "RECALL:" + recallId + ":" + affected.getOrganization().getId(),
                    "/app/recalls",
                    "RECALL",
                    recallId,
                    null,
                    affected.getOrganization(),
                    null
            );
        }

        RecallResponse response = RecallResponse.from(saved, transfers);
        sseService.broadcast("RECALL_UPDATED", response);
        return response;
    }

    @Transactional
    public RecallResponse acknowledgeRecall(String recallId, User currentUser) {
        RecallCase recallCase = recallCaseRepository.findById(recallId)
                .orElseThrow(() -> new ResourceNotFoundException("RecallCase", "id", recallId));
        RecallAffectedOrg entry = findAuthorizedAffectedOrg(recallCase, null, currentUser);

        Instant now = Instant.now();
        entry.setAcknowledged(true);
        entry.setAcknowledgedAt(now);
        if ("PENDING_ACK".equals(entry.getRecoveryStatus())) {
            entry.setRecoveryStatus("ACKNOWLEDGED");
        }
        entry.setUpdatedAt(now);
        affectedOrgRepository.save(entry);

        if ("INITIATED".equals(recallCase.getStatus()) || "NOTIFICATIONS_SENT".equals(recallCase.getStatus())) {
            recallCase.setStatus("ACKNOWLEDGED");
        }
        recallCase.setUpdatedAt(now);
        RecallCase saved = recallCaseRepository.save(recallCase);

        List<Transfer> transfers = transferRepository.findAllByBatchOrderByInitiatedAtAsc(saved.getBatch());
        RecallResponse response = RecallResponse.from(saved, transfers);
        sseService.broadcast("RECALL_UPDATED", response);
        return response;
    }

    @Transactional
    public RecallResponse updateRecovery(String recallId, UpdateRecoveryRequest req, User currentUser) {
        RecallCase recallCase = recallCaseRepository.findById(recallId)
                .orElseThrow(() -> new ResourceNotFoundException("RecallCase", "id", recallId));
        if ("CLOSED".equals(recallCase.getStatus())) {
            throw new BadRequestException("Recall " + recallId + " is already closed.");
        }

        RecallAffectedOrg entry = findAuthorizedAffectedOrg(recallCase, req.getOrganizationId(), currentUser);

        Instant now = Instant.now();
        entry.setAcknowledged(true);
        if (entry.getAcknowledgedAt() == null) entry.setAcknowledgedAt(now);
        entry.setReportedAffectedUnits(req.getReportedAffectedUnits());
        entry.setRecoveredUnits(req.getRecoveredUnits());
        entry.setDisposedUnits(req.getDisposedUnits());
        entry.setRecoveryNotes(req.getRecoveryNotes() != null ? req.getRecoveryNotes().trim() : null);

        String requestedStatus = req.getRecoveryStatus() != null && !req.getRecoveryStatus().isBlank()
                ? req.getRecoveryStatus().trim().toUpperCase()
                : ((req.getDisposedUnits() > 0 && req.getRecoveredUnits() == 0) ? "DISPOSED"
                        : ((req.getRecoveredUnits() > 0 || req.getDisposedUnits() > 0) ? "RECOVERED" : "RECOVERY_IN_PROGRESS"));
        if (!Set.of("ACKNOWLEDGED", "RECOVERY_IN_PROGRESS", "RECOVERED", "DISPOSED").contains(requestedStatus)) {
            throw new BadRequestException("Invalid recoveryStatus: " + requestedStatus);
        }
        entry.setRecoveryStatus(requestedStatus);
        entry.setUpdatedAt(now);
        affectedOrgRepository.save(entry);

        int sumRecovered = recallCase.getAffectedOrganizations().stream().mapToInt(RecallAffectedOrg::getRecoveredUnits).sum();
        int sumDisposed = recallCase.getAffectedOrganizations().stream().mapToInt(RecallAffectedOrg::getDisposedUnits).sum();
        if (sumRecovered + sumDisposed > recallCase.getTotalQuantity()) {
            throw new BadRequestException("Total recovered and disposed units cannot exceed batch quantity (" + recallCase.getTotalQuantity() + ").");
        }

        recallCase.setRecoveredQuantity(sumRecovered);
        recallCase.setDisposedQuantity(sumDisposed);

        int targetTotal = Math.max(recallCase.getDistributedQuantity(), recallCase.getTotalQuantity());
        boolean allTerminal = recallCase.getAffectedOrganizations().stream()
                .allMatch(o -> "RECOVERED".equals(o.getRecoveryStatus()) || "DISPOSED".equals(o.getRecoveryStatus()));
        if (allTerminal || (targetTotal > 0 && sumRecovered + sumDisposed >= targetTotal)) {
            recallCase.setStatus("RECOVERED");
        } else {
            recallCase.setStatus("RECOVERY_IN_PROGRESS");
        }
        recallCase.setUpdatedAt(now);

        RecallCase saved = recallCaseRepository.save(recallCase);
        List<Transfer> transfers = transferRepository.findAllByBatchOrderByInitiatedAtAsc(saved.getBatch());
        RecallResponse response = RecallResponse.from(saved, transfers);
        sseService.broadcast("RECALL_UPDATED", response);
        return response;
    }

    @Transactional
    public RecallResponse closeRecall(String recallId, User currentUser) {
        RecallCase recallCase = recallCaseRepository.findById(recallId)
                .orElseThrow(() -> new ResourceNotFoundException("RecallCase", "id", recallId));
        if (currentUser == null || (currentUser.getRole() != Role.ADMIN
                && (currentUser.getOrganization() == null
                || !recallCase.getInitiatingOrg().getId().equals(currentUser.getOrganization().getId())))) {
            throw new ForbiddenActionException("Only the initiating organization or system ADMIN can close this recall.");
        }

        Instant now = Instant.now();
        recallCase.setStatus("CLOSED");
        recallCase.setClosedAt(now);
        recallCase.setUpdatedAt(now);
        RecallCase saved = recallCaseRepository.save(recallCase);

        List<Transfer> transfers = transferRepository.findAllByBatchOrderByInitiatedAtAsc(saved.getBatch());
        RecallResponse response = RecallResponse.from(saved, transfers);
        sseService.broadcast("RECALL_UPDATED", response);
        return response;
    }

    @Transactional(readOnly = true)
    public List<RecallResponse> listRecalls(User currentUser, String status, String severity, String search) {
        String statusF = status != null && !status.isBlank() && !"ALL".equalsIgnoreCase(status) ? status.trim().toUpperCase() : null;
        String sevF = severity != null && !severity.isBlank() && !"ALL".equalsIgnoreCase(severity) ? severity.trim().toUpperCase() : null;
        String qF = search != null && !search.isBlank() ? search.trim().toLowerCase() : null;

        return recallCaseRepository.findAllByOrderByCreatedAtDesc().stream()
                .filter(rc -> isRecallVisibleToUser(rc, currentUser))
                .filter(rc -> statusF == null || statusF.equalsIgnoreCase(rc.getStatus()))
                .filter(rc -> sevF == null || sevF.equalsIgnoreCase(rc.getSeverity()))
                .filter(rc -> qF == null
                        || rc.getId().toLowerCase().contains(qF)
                        || rc.getBatch().getId().toLowerCase().contains(qF)
                        || rc.getMedicineName().toLowerCase().contains(qF)
                        || rc.getReason().toLowerCase().contains(qF))
                .map(rc -> RecallResponse.from(rc, transferRepository.findAllByBatchOrderByInitiatedAtAsc(rc.getBatch())))
                .toList();
    }

    @Transactional(readOnly = true)
    public RecallResponse getRecall(String recallId, User currentUser) {
        RecallCase rc = recallCaseRepository.findById(recallId)
                .orElseThrow(() -> new ResourceNotFoundException("RecallCase", "id", recallId));
        if (!isRecallVisibleToUser(rc, currentUser)) {
            throw new ForbiddenActionException("You are not authorized to view recall " + recallId);
        }
        return RecallResponse.from(rc, transferRepository.findAllByBatchOrderByInitiatedAtAsc(rc.getBatch()));
    }

    @Transactional(readOnly = true)
    public Optional<RecallSummaryDto> getSummaryForBatch(String batchId) {
        return recallCaseRepository.findFirstByBatchIdOrderByCreatedAtDesc(batchId)
                .map(RecallSummaryDto::from);
    }

    @Transactional
    public void ensureRecallCaseForBatchRecall(MedicineBatch batch, User currentUser, String blockchainStatus, String txHash) {
        if (recallCaseRepository.existsByBatchId(batch.getId())) {
            return;
        }
        String recallId = generateRecallId();
        Instant now = Instant.now();
        List<Transfer> transfers = transferRepository.findAllByBatchOrderByInitiatedAtAsc(batch);
        boolean wasDistributed = !transfers.isEmpty() || !batch.getCurrentOwner().getId().equals(batch.getManufacturer().getId());

        RecallCase recallCase = RecallCase.builder()
                .id(recallId)
                .batch(batch)
                .medicineName(batch.getMedicineName())
                .initiatingOrg(currentUser.getOrganization())
                .initiatedBy(currentUser)
                .reason("Manufacturer initiated recall on batch " + batch.getId())
                .description("Recall triggered from batch detail screen.")
                .requiredAction("Quarantine batch immediately and halt transfers.")
                .severity("HIGH")
                .status("NOTIFICATIONS_SENT")
                .totalQuantity(batch.getQuantity())
                .distributedQuantity(wasDistributed ? batch.getQuantity() : 0)
                .blockchainStatus(blockchainStatus)
                .blockchainTxHash(txHash)
                .createdAt(now)
                .updatedAt(now)
                .build();

        Map<UUID, RecallAffectedOrg> orgMap = new LinkedHashMap<>();
        registerAffectedOrg(orgMap, recallCase, batch.getManufacturer(), "MANUFACTURER",
                batch.getCurrentOwner().getId().equals(batch.getManufacturer().getId()) ? batch.getQuantity() : 0, now);
        for (Transfer t : transfers) {
            registerAffectedOrg(orgMap, recallCase, t.getFromOrg(), t.getFromOrg().getType().name(), 0, now);
            registerAffectedOrg(orgMap, recallCase, t.getToOrg(), t.getToOrg().getType().name(),
                    batch.getCurrentOwner().getId().equals(t.getToOrg().getId()) ? batch.getQuantity() : 0, now);
        }
        registerAffectedOrg(orgMap, recallCase, batch.getCurrentOwner(),
                batch.getCurrentOwner().getType().name(), batch.getQuantity(), now);

        recallCase.getAffectedOrganizations().addAll(orgMap.values());
        RecallCase saved = recallCaseRepository.save(recallCase);

        for (RecallAffectedOrg affected : saved.getAffectedOrganizations()) {
            notificationService.notifyWithDedup(
                    "RECALL ALERT (HIGH): " + batch.getMedicineName() + " [" + batch.getId() + "]",
                    saved.getReason(),
                    Notification.NotificationType.RECALL_ALERT,
                    "HIGH",
                    "RECALL",
                    "RECALL:" + recallId + ":" + affected.getOrganization().getId(),
                    "/app/recalls",
                    "RECALL",
                    recallId,
                    null,
                    affected.getOrganization(),
                    null
            );
        }
        sseService.broadcast("RECALL_UPDATED", RecallResponse.from(saved, transfers));
    }

    private RecallAffectedOrg findAuthorizedAffectedOrg(RecallCase recallCase, UUID explicitOrgId, User currentUser) {
        if (currentUser == null || currentUser.getOrganization() == null) {
            throw new ForbiddenActionException("Organization authentication required.");
        }
        UUID targetOrgId;
        if (explicitOrgId != null && currentUser.getRole() == Role.ADMIN) {
            targetOrgId = explicitOrgId;
        } else {
            if (explicitOrgId != null && !explicitOrgId.equals(currentUser.getOrganization().getId())) {
                throw new ForbiddenActionException("You can only report recovery for your own organization.");
            }
            targetOrgId = currentUser.getOrganization().getId();
        }
        return affectedOrgRepository.findByRecallCaseIdAndOrganizationId(recallCase.getId(), targetOrgId)
                .orElseThrow(() -> new ForbiddenActionException("Your organization is not listed as an affected participant in recall " + recallCase.getId()));
    }

    private boolean isRecallVisibleToUser(RecallCase rc, User currentUser) {
        if (currentUser == null || currentUser.getRole() == Role.ADMIN) {
            return true;
        }
        if (currentUser.getOrganization() == null) {
            return false;
        }
        UUID orgId = currentUser.getOrganization().getId();
        if (rc.getInitiatingOrg().getId().equals(orgId)
                || rc.getBatch().getManufacturer().getId().equals(orgId)
                || rc.getBatch().getCurrentOwner().getId().equals(orgId)) {
            return true;
        }
        return rc.getAffectedOrganizations().stream().anyMatch(o -> o.getOrganization().getId().equals(orgId));
    }

    private void registerAffectedOrg(
            Map<UUID, RecallAffectedOrg> map,
            RecallCase recallCase,
            Organization org,
            String roleInChain,
            int custodyQty,
            Instant now
    ) {
        if (org == null) return;
        RecallAffectedOrg existing = map.get(org.getId());
        if (existing == null) {
            map.put(org.getId(), RecallAffectedOrg.builder()
                    .recallCase(recallCase)
                    .organization(org)
                    .roleInChain(roleInChain)
                    .custodyQuantity(custodyQty)
                    .recoveryStatus("PENDING_ACK")
                    .updatedAt(now)
                    .build());
        } else if (custodyQty > existing.getCustodyQuantity()) {
            existing.setCustodyQuantity(custodyQty);
        }
    }

    private String normalizeSeverity(String severity) {
        if (severity == null || severity.isBlank()) return "HIGH";
        String upper = severity.trim().toUpperCase();
        if (!VALID_SEVERITIES.contains(upper)) {
            throw new BadRequestException("Invalid recall severity: " + severity);
        }
        return upper;
    }

    private synchronized String generateRecallId() {
        int year = LocalDate.now(ZoneOffset.UTC).getYear();
        long seq = recallCaseRepository.count() + 1;
        String id = String.format("MC-REC-%d-%04d", year, seq);
        while (recallCaseRepository.existsById(id)) {
            seq++;
            id = String.format("MC-REC-%d-%04d", year, seq);
        }
        return id;
    }
}
