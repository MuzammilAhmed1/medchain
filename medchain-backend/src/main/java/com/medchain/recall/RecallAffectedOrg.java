package com.medchain.recall;

import com.medchain.org.Organization;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "recall_affected_orgs", indexes = {
        @Index(name = "idx_rao_recall", columnList = "recall_id"),
        @Index(name = "idx_rao_org", columnList = "organization_id")
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class RecallAffectedOrg {

    @Id
    @GeneratedValue
    private UUID id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "recall_id", nullable = false)
    private RecallCase recallCase;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "organization_id", nullable = false)
    private Organization organization;

    @Column(name = "role_in_chain", nullable = false)
    private String roleInChain; // MANUFACTURER, DISTRIBUTOR, PHARMACY

    @Column(name = "custody_quantity", nullable = false)
    @Builder.Default
    private int custodyQuantity = 0;

    @Column(nullable = false)
    @Builder.Default
    private boolean acknowledged = false;

    @Column(name = "acknowledged_at")
    private Instant acknowledgedAt;

    @Column(name = "reported_affected_units", nullable = false)
    @Builder.Default
    private int reportedAffectedUnits = 0;

    @Column(name = "recovered_units", nullable = false)
    @Builder.Default
    private int recoveredUnits = 0;

    @Column(name = "disposed_units", nullable = false)
    @Builder.Default
    private int disposedUnits = 0;

    @Column(name = "recovery_status", nullable = false)
    @Builder.Default
    private String recoveryStatus = "PENDING_ACK"; // PENDING_ACK, ACKNOWLEDGED, RECOVERY_IN_PROGRESS, RECOVERED, DISPOSED

    @Column(name = "recovery_notes", length = 1000)
    private String recoveryNotes;

    @Column(name = "updated_at", nullable = false)
    @Builder.Default
    private Instant updatedAt = Instant.now();
}
