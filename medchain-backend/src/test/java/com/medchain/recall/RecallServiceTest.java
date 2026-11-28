package com.medchain.recall;

import com.medchain.audit.AuditEventService;
import com.medchain.auth.Role;
import com.medchain.auth.User;
import com.medchain.batch.BatchRepository;
import com.medchain.batch.BatchStatus;
import com.medchain.batch.MedicineBatch;
import com.medchain.blockchain.BlockchainClient;
import com.medchain.blockchain.BlockchainProperties;
import com.medchain.common.exception.BadRequestException;
import com.medchain.common.exception.ForbiddenActionException;
import com.medchain.events.SseService;
import com.medchain.notification.NotificationService;
import com.medchain.org.OrgType;
import com.medchain.org.Organization;
import com.medchain.recall.dto.InitiateRecallRequest;
import com.medchain.recall.dto.RecallResponse;
import com.medchain.recall.dto.UpdateRecoveryRequest;
import com.medchain.transfer.Transfer;
import com.medchain.transfer.TransferRepository;
import com.medchain.transfer.TransferStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class RecallServiceTest {

    @Mock
    private RecallCaseRepository recallCaseRepository;
    @Mock
    private RecallAffectedOrgRepository affectedOrgRepository;
    @Mock
    private BatchRepository batchRepository;
    @Mock
    private TransferRepository transferRepository;
    @Mock
    private AuditEventService auditEventService;
    @Mock
    private BlockchainClient blockchainClient;
    @Mock
    private BlockchainProperties blockchainProperties;
    @Mock
    private NotificationService notificationService;
    @Mock
    private SseService sseService;

    @InjectMocks
    private RecallService recallService;

    private Organization mfg;
    private Organization dist;
    private Organization pharm;
    private User mfgUser;
    private User distUser;
    private MedicineBatch batch;

    @BeforeEach
    void setUp() {
        mfg = Organization.builder().id(UUID.randomUUID()).name("Apex Pharma").type(OrgType.MANUFACTURER).build();
        dist = Organization.builder().id(UUID.randomUUID()).name("Apollo Dist").type(OrgType.DISTRIBUTOR).build();
        pharm = Organization.builder().id(UUID.randomUUID()).name("City Pharmacy").type(OrgType.PHARMACY).build();
        mfgUser = User.builder().id(UUID.randomUUID()).name("Alice").role(Role.MANUFACTURER).organization(mfg).build();
        distUser = User.builder().id(UUID.randomUUID()).name("Bob").role(Role.DISTRIBUTOR).organization(dist).build();

        batch = MedicineBatch.builder()
                .id("MC-2026-00050")
                .medicineName("Ceftriaxone 1g")
                .manufacturer(mfg)
                .currentOwner(pharm)
                .quantity(500)
                .status(BatchStatus.RECEIVED)
                .createdAt(Instant.now())
                .build();
    }

    @Test
    void initiateRecallAutoDetectsAllSupplyChainOrgsAndMarksBlockchainFailedOnError() {
        Transfer t1 = Transfer.builder().id(UUID.randomUUID()).batch(batch).fromOrg(mfg).toOrg(dist).status(TransferStatus.RECEIVED).initiatedAt(Instant.now()).build();
        Transfer t2 = Transfer.builder().id(UUID.randomUUID()).batch(batch).fromOrg(dist).toOrg(pharm).status(TransferStatus.RECEIVED).initiatedAt(Instant.now()).build();

        when(batchRepository.findById("MC-2026-00050")).thenReturn(Optional.of(batch));
        when(recallCaseRepository.existsByBatchId("MC-2026-00050")).thenReturn(false);
        when(transferRepository.findAllByBatchOrderByInitiatedAtAsc(batch)).thenReturn(List.of(t1, t2));
        when(blockchainProperties.enabled()).thenReturn(true);
        when(blockchainClient.recordRecalled(batch)).thenThrow(new RuntimeException("RPC offline"));
        when(recallCaseRepository.count()).thenReturn(0L);
        when(recallCaseRepository.existsById("MC-REC-2026-0001")).thenReturn(false);
        when(recallCaseRepository.save(any(RecallCase.class))).thenAnswer(inv -> inv.getArgument(0));

        InitiateRecallRequest req = new InitiateRecallRequest("MC-2026-00050", "Sterility defect detected", "CRITICAL", "Desc", "Quarantine");
        RecallResponse res = recallService.initiateRecall(req, mfgUser);

        assertThat(res.getRecallId()).startsWith("MC-REC-");
        assertThat(res.getStatus()).isEqualTo("NOTIFICATIONS_SENT");
        assertThat(res.getBlockchainStatus()).isEqualTo("FAILED");
        assertThat(res.getBlockchainTxHash()).isNull();
        assertThat(res.getAffectedOrganizations()).hasSize(3);
        assertThat(batch.getStatus()).isEqualTo(BatchStatus.RECALLED);
        verify(notificationService, times(3)).notifyWithDedup(any(), any(), any(), eq("CRITICAL"), eq("RECALL"), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void distributorCannotInitiateRecall() {
        when(batchRepository.findById("MC-2026-00050")).thenReturn(Optional.of(batch));

        InitiateRecallRequest req = new InitiateRecallRequest("MC-2026-00050", "Unauthorized", "HIGH", null, null);
        assertThatThrownBy(() -> recallService.initiateRecall(req, distUser))
                .isInstanceOf(ForbiddenActionException.class);
    }

    @Test
    void updateRecoveryComputesTotalsAndRejectsExcessUnits() {
        RecallCase rc = RecallCase.builder()
                .id("MC-REC-2026-0001")
                .batch(batch)
                .medicineName("Ceftriaxone 1g")
                .initiatingOrg(mfg)
                .reason("Defect")
                .status("NOTIFICATIONS_SENT")
                .totalQuantity(500)
                .distributedQuantity(500)
                .build();
        RecallAffectedOrg distEntry = RecallAffectedOrg.builder()
                .id(UUID.randomUUID())
                .recallCase(rc)
                .organization(dist)
                .roleInChain("DISTRIBUTOR")
                .build();
        rc.getAffectedOrganizations().add(distEntry);

        when(recallCaseRepository.findById("MC-REC-2026-0001")).thenReturn(Optional.of(rc));
        when(affectedOrgRepository.findByRecallCaseIdAndOrganizationId("MC-REC-2026-0001", dist.getId()))
                .thenReturn(Optional.of(distEntry));
        when(recallCaseRepository.save(any(RecallCase.class))).thenAnswer(inv -> inv.getArgument(0));
        when(transferRepository.findAllByBatchOrderByInitiatedAtAsc(batch)).thenReturn(List.of());

        UpdateRecoveryRequest validReq = new UpdateRecoveryRequest();
        validReq.setReportedAffectedUnits(200);
        validReq.setRecoveredUnits(150);
        validReq.setDisposedUnits(50);
        RecallResponse updated = recallService.updateRecovery("MC-REC-2026-0001", validReq, distUser);
        assertThat(updated.getRecoveredQuantity()).isEqualTo(150);
        assertThat(updated.getDisposedQuantity()).isEqualTo(50);
        assertThat(updated.getCompletionPercentage()).isEqualTo(40.0);

        UpdateRecoveryRequest invalidReq = new UpdateRecoveryRequest();
        invalidReq.setRecoveredUnits(600);
        assertThatThrownBy(() -> recallService.updateRecovery("MC-REC-2026-0001", invalidReq, distUser))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("cannot exceed batch quantity");
    }
}
