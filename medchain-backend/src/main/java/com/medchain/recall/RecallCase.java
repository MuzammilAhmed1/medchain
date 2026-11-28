package com.medchain.recall;

import com.medchain.auth.User;
import com.medchain.batch.MedicineBatch;
import com.medchain.org.Organization;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "recall_cases", indexes = {
        @Index(name = "idx_recall_batch", columnList = "batch_id"),
        @Index(name = "idx_recall_status", columnList = "status"),
        @Index(name = "idx_recall_created", columnList = "created_at")
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class RecallCase {

    @Id
    private String id; // e.g. MC-REC-2026-0001

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "batch_id", nullable = false)
    private MedicineBatch batch;

    @Column(name = "medicine_name", nullable = false)
    private String medicineName;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "initiating_org_id", nullable = false)
    private Organization initiatingOrg;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "initiated_by_id")
    private User initiatedBy;

    @Column(nullable = false, length = 500)
    private String reason;

    @Column(length = 1500)
    private String description;

    @Column(name = "required_action", length = 1000)
    private String requiredAction;

    @Column(nullable = false)
    @Builder.Default
    private String severity = "HIGH"; // LOW, MEDIUM, HIGH, CRITICAL

    @Column(nullable = false)
    @Builder.Default
    private String status = "INITIATED"; // INITIATED, NOTIFICATIONS_SENT, ACKNOWLEDGED, RECOVERY_IN_PROGRESS, RECOVERED, CLOSED

    @Column(name = "total_quantity", nullable = false)
    private int totalQuantity;

    @Column(name = "distributed_quantity", nullable = false)
    private int distributedQuantity;

    @Column(name = "recovered_quantity", nullable = false)
    @Builder.Default
    private int recoveredQuantity = 0;

    @Column(name = "disposed_quantity", nullable = false)
    @Builder.Default
    private int disposedQuantity = 0;

    @Column(name = "blockchain_status", nullable = false)
    @Builder.Default
    private String blockchainStatus = "PENDING"; // CONFIRMED, PENDING, FAILED, DISABLED

    @Column(name = "blockchain_tx_hash")
    private String blockchainTxHash;

    @OneToMany(mappedBy = "recallCase", cascade = CascadeType.ALL, orphanRemoval = true)
    @Builder.Default
    private List<RecallAffectedOrg> affectedOrganizations = new ArrayList<>();

    @Column(name = "created_at", nullable = false, updatable = false)
    @Builder.Default
    private Instant createdAt = Instant.now();

    @Column(name = "updated_at", nullable = false)
    @Builder.Default
    private Instant updatedAt = Instant.now();

    @Column(name = "closed_at")
    private Instant closedAt;
}
