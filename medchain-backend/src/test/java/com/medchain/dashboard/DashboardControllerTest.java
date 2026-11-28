package com.medchain.dashboard;

import com.medchain.audit.AuditEventService;
import com.medchain.auth.Role;
import com.medchain.auth.User;
import com.medchain.batch.BatchRepository;
import com.medchain.batch.BatchStatus;
import com.medchain.batch.MedicineBatch;
import com.medchain.org.OrgType;
import com.medchain.org.Organization;
import com.medchain.transfer.Transfer;
import com.medchain.transfer.TransferRepository;
import com.medchain.transfer.TransferStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.ResponseEntity;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DashboardControllerTest {

    @Mock
    private BatchRepository batchRepository;
    @Mock
    private TransferRepository transferRepository;
    @Mock
    private AuditEventService auditEventService;

    @InjectMocks
    private DashboardController dashboardController;

    @Test
    void distributorDashboardStatsIncludeIncomingInTransitBatches() {
        Organization mfg = Organization.builder().id(UUID.randomUUID()).name("Apex Pharma").type(OrgType.MANUFACTURER).build();
        Organization dist = Organization.builder().id(UUID.randomUUID()).name("Apollo").type(OrgType.DISTRIBUTOR).build();
        User distUser = User.builder().id(UUID.randomUUID()).name("Apollo User").role(Role.DISTRIBUTOR).organization(dist).build();

        MedicineBatch receivedBatch = MedicineBatch.builder()
                .id("MC-2026-00001")
                .medicineName("Insulin")
                .manufacturer(mfg)
                .currentOwner(dist)
                .status(BatchStatus.RECEIVED)
                .manufacturingDate(LocalDate.now().minusDays(3))
                .expiryDate(LocalDate.now().plusYears(1))
                .quantity(100)
                .createdAt(Instant.now().minusSeconds(300))
                .build();

        MedicineBatch inTransitBatch = MedicineBatch.builder()
                .id("MC-2026-00002")
                .medicineName("Amoxicillin")
                .manufacturer(mfg)
                .currentOwner(mfg)
                .status(BatchStatus.IN_TRANSIT)
                .manufacturingDate(LocalDate.now().minusDays(2))
                .expiryDate(LocalDate.now().plusYears(1))
                .quantity(200)
                .createdAt(Instant.now().minusSeconds(100))
                .build();

        Transfer incomingTransfer = Transfer.builder()
                .id(UUID.randomUUID())
                .batch(inTransitBatch)
                .fromOrg(mfg)
                .toOrg(dist)
                .status(TransferStatus.IN_TRANSIT)
                .initiatedAt(Instant.now().minusSeconds(60))
                .build();

        when(batchRepository.findAllByManufacturerOrCurrentOwnerOrderByCreatedAtDesc(dist, dist))
                .thenReturn(List.of(receivedBatch));
        when(transferRepository.findAllByFromOrgOrToOrgOrderByInitiatedAtDesc(dist, dist))
                .thenReturn(List.of(incomingTransfer));
        when(auditEventService.getRecentActivity()).thenReturn(Collections.emptyList());

        ResponseEntity<DashboardResponse> res = dashboardController.get(distUser);
        DashboardStats stats = res.getBody().stats();

        assertThat(stats.total()).isEqualTo(2);
        assertThat(stats.inTransit()).isEqualTo(1);
        assertThat(stats.received()).isEqualTo(1);
    }
}
