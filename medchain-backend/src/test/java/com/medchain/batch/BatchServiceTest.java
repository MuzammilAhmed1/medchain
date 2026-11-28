package com.medchain.batch;

import com.medchain.ai.AiRiskClient;
import com.medchain.audit.AuditEventService;
import com.medchain.auth.Role;
import com.medchain.auth.User;
import com.medchain.batch.dto.BatchDetailResponse;
import com.medchain.batch.dto.CreateBatchRequest;
import com.medchain.blockchain.BlockchainClient;
import com.medchain.blockchain.BlockchainEventRepository;
import com.medchain.common.exception.BadRequestException;
import com.medchain.common.exception.ForbiddenActionException;
import com.medchain.org.OrgType;
import com.medchain.org.Organization;
import com.medchain.transfer.TransferRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collections;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class BatchServiceTest {

    @Mock
    private BatchRepository batchRepository;
    @Mock
    private TransferRepository transferRepository;
    @Mock
    private BlockchainEventRepository blockchainEventRepository;
    @Mock
    private BlockchainClient blockchainClient;
    @Mock
    private AiRiskClient aiRiskClient;
    @Mock
    private AuditEventService auditEventService;

    @InjectMocks
    private BatchService batchService;

    private Organization mfgOrg;
    private Organization otherOrg;
    private User mfgUser;
    private User otherUser;
    private MedicineBatch batch;

    @BeforeEach
    void setUp() {
        mfgOrg = Organization.builder().id(UUID.randomUUID()).name("Apex Pharma").type(OrgType.MANUFACTURER).build();
        otherOrg = Organization.builder().id(UUID.randomUUID()).name("Other Org").type(OrgType.DISTRIBUTOR).build();
        mfgUser = User.builder().id(UUID.randomUUID()).name("Alice").email("alice@apex.com").role(Role.MANUFACTURER).organization(mfgOrg).build();
        otherUser = User.builder().id(UUID.randomUUID()).name("Eve").email("eve@other.com").role(Role.DISTRIBUTOR).organization(otherOrg).build();

        batch = MedicineBatch.builder()
                .id("MC-2026-00001")
                .batchNumber("MC-2026-00001")
                .medicineName("Insulin")
                .manufacturer(mfgOrg)
                .currentOwner(mfgOrg)
                .manufacturingDate(LocalDate.now().minusDays(2))
                .expiryDate(LocalDate.now().plusYears(1))
                .quantity(100)
                .status(BatchStatus.CREATED)
                .createdAt(Instant.now())
                .build();
    }

    @Test
    void createBatchRejectsExpiryBeforeOrEqualManufacturingDate() {
        LocalDate mfgDate = LocalDate.now();
        CreateBatchRequest invalidReq = new CreateBatchRequest(
                "Paracetamol",
                mfgDate,
                mfgDate,
                100
        );

        assertThatThrownBy(() -> batchService.createBatch(invalidReq, mfgUser))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("Expiry date must be strictly after manufacturing date");

        verify(batchRepository, never()).save(any());
    }

    @Test
    void recallRejectsAlreadyRecalledBatch() {
        batch.setStatus(BatchStatus.RECALLED);
        when(batchRepository.findById("MC-2026-00001")).thenReturn(Optional.of(batch));

        assertThatThrownBy(() -> batchService.recall("MC-2026-00001", mfgUser))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("already been recalled");
    }

    @Test
    void getDetailRejectsUnauthorizedOrganization() {
        when(batchRepository.findById("MC-2026-00001")).thenReturn(Optional.of(batch));
        when(transferRepository.findAllByBatchOrderByInitiatedAtAsc(batch)).thenReturn(Collections.emptyList());

        assertThatThrownBy(() -> batchService.getDetail("MC-2026-00001", otherUser))
                .isInstanceOf(ForbiddenActionException.class)
                .hasMessageContaining("not authorized");
    }

    @Test
    void getDetailAllowsManufacturer() {
        when(batchRepository.findById("MC-2026-00001")).thenReturn(Optional.of(batch));
        when(transferRepository.findAllByBatchOrderByInitiatedAtAsc(batch)).thenReturn(Collections.emptyList());
        when(blockchainEventRepository.findAllByBatchOrderByTimestampAsc(batch)).thenReturn(Collections.emptyList());
        when(auditEventService.getTimelineForBatch(batch)).thenReturn(Collections.emptyList());

        BatchDetailResponse detail = batchService.getDetail("MC-2026-00001", mfgUser);
        assertThat(detail.id()).isEqualTo("MC-2026-00001");
    }
}
