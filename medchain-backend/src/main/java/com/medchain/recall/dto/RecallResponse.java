package com.medchain.recall.dto;

import com.medchain.recall.RecallAffectedOrg;
import com.medchain.recall.RecallCase;
import com.medchain.transfer.Transfer;
import lombok.Builder;
import lombok.Getter;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Getter
@Builder
public class RecallResponse {
    private String recallId;
    private String batchId;
    private String medicineName;
    private String currentBatchOwner;
    private String initiatingOrg;
    private String reason;
    private String description;
    private String requiredAction;
    private String severity;
    private String status;
    private int totalQuantity;
    private int distributedQuantity;
    private int recoveredQuantity;
    private int disposedQuantity;
    private int pendingRecoveryQuantity;
    private double completionPercentage;
    private String blockchainStatus;
    private String blockchainTxHash;
    private Instant createdAt;
    private Instant updatedAt;
    private Instant closedAt;
    private List<AffectedOrgDto> affectedOrganizations;
    private List<RelatedShipmentDto> relatedShipments;

    @Getter
    @Builder
    public static class AffectedOrgDto {
        private UUID id;
        private UUID organizationId;
        private String organizationName;
        private String roleInChain;
        private int custodyQuantity;
        private boolean acknowledged;
        private Instant acknowledgedAt;
        private int reportedAffectedUnits;
        private int recoveredUnits;
        private int disposedUnits;
        private String recoveryStatus;
        private String recoveryNotes;
        private Instant updatedAt;

        public static AffectedOrgDto from(RecallAffectedOrg o) {
            return AffectedOrgDto.builder()
                    .id(o.getId())
                    .organizationId(o.getOrganization().getId())
                    .organizationName(o.getOrganization().getName())
                    .roleInChain(o.getRoleInChain())
                    .custodyQuantity(o.getCustodyQuantity())
                    .acknowledged(o.isAcknowledged())
                    .acknowledgedAt(o.getAcknowledgedAt())
                    .reportedAffectedUnits(o.getReportedAffectedUnits())
                    .recoveredUnits(o.getRecoveredUnits())
                    .disposedUnits(o.getDisposedUnits())
                    .recoveryStatus(o.getRecoveryStatus())
                    .recoveryNotes(o.getRecoveryNotes())
                    .updatedAt(o.getUpdatedAt())
                    .build();
        }
    }

    @Getter
    @Builder
    public static class RelatedShipmentDto {
        private UUID transferId;
        private String shipmentNumber;
        private String fromOrg;
        private String toOrg;
        private String status;
        private Instant initiatedAt;

        public static RelatedShipmentDto from(Transfer t) {
            return RelatedShipmentDto.builder()
                    .transferId(t.getId())
                    .shipmentNumber(t.getShipmentNumber())
                    .fromOrg(t.getFromOrg().getName())
                    .toOrg(t.getToOrg().getName())
                    .status(t.getStatus().name())
                    .initiatedAt(t.getInitiatedAt())
                    .build();
        }
    }

    public static RecallResponse from(RecallCase r, List<Transfer> transfers) {
        int handled = r.getRecoveredQuantity() + r.getDisposedQuantity();
        int targetTotal = Math.max(r.getDistributedQuantity(), r.getTotalQuantity());
        int pending = Math.max(0, targetTotal - handled);
        double pct = targetTotal > 0 ? Math.min(100.0, Math.round((handled * 1000.0) / targetTotal) / 10.0) : 0.0;

        return RecallResponse.builder()
                .recallId(r.getId())
                .batchId(r.getBatch().getId())
                .medicineName(r.getMedicineName())
                .currentBatchOwner(r.getBatch().getCurrentOwner().getName())
                .initiatingOrg(r.getInitiatingOrg().getName())
                .reason(r.getReason())
                .description(r.getDescription())
                .requiredAction(r.getRequiredAction())
                .severity(r.getSeverity())
                .status(r.getStatus())
                .totalQuantity(r.getTotalQuantity())
                .distributedQuantity(r.getDistributedQuantity())
                .recoveredQuantity(r.getRecoveredQuantity())
                .disposedQuantity(r.getDisposedQuantity())
                .pendingRecoveryQuantity(pending)
                .completionPercentage(pct)
                .blockchainStatus(r.getBlockchainStatus())
                .blockchainTxHash(r.getBlockchainTxHash())
                .createdAt(r.getCreatedAt())
                .updatedAt(r.getUpdatedAt())
                .closedAt(r.getClosedAt())
                .affectedOrganizations(r.getAffectedOrganizations().stream().map(AffectedOrgDto::from).toList())
                .relatedShipments(transfers.stream().map(RelatedShipmentDto::from).toList())
                .build();
    }
}
