package com.medchain.anomaly;

import com.medchain.ai.AiRiskClient;
import com.medchain.ai.dto.AiFraudResponse;
import com.medchain.anomaly.dto.AnomalyResponse;
import com.medchain.audit.AuditEventRepository;
import com.medchain.auth.Role;
import com.medchain.auth.User;
import com.medchain.batch.BatchRepository;
import com.medchain.batch.MedicineBatch;
import com.medchain.events.SseService;
import com.medchain.notification.NotificationService;
import com.medchain.org.OrgType;
import com.medchain.org.Organization;
import com.medchain.transfer.TransferRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AnomalyServiceTest {

    @Mock
    private AnomalyEventRepository anomalyRepository;
    @Mock
    private BatchRepository batchRepository;
    @Mock
    private TransferRepository transferRepository;
    @Mock
    private AuditEventRepository auditEventRepository;
    @Mock
    private AiRiskClient aiRiskClient;
    @Mock
    private SseService sseService;
    @Mock
    private NotificationService notificationService;

    @InjectMocks
    private AnomalyService anomalyService;

    @Test
    void analyzeBatchAnomaliesBroadcastsDtoNotRawEntity() {
        Organization org = Organization.builder().id(UUID.randomUUID()).name("Apex Pharma").type(OrgType.MANUFACTURER).build();
        MedicineBatch batch = MedicineBatch.builder().id("MC-2026-00001").medicineName("Insulin").manufacturer(org).currentOwner(org).build();

        AiFraudResponse aiRes = new AiFraudResponse();
        aiRes.setFraudScore(85);
        aiRes.setRiskLevel("HIGH");
        aiRes.setExplanation("Circular route detected");

        when(batchRepository.findById("MC-2026-00001")).thenReturn(Optional.of(batch));
        when(transferRepository.findAllByBatchOrderByInitiatedAtAsc(batch)).thenReturn(Collections.emptyList());
        when(batchRepository.findAll()).thenReturn(List.of(batch));
        when(aiRiskClient.analyzeFraud(any())).thenReturn(Optional.of(aiRes));
        when(anomalyRepository.save(any(AnomalyEvent.class))).thenAnswer(inv -> {
            AnomalyEvent ev = inv.getArgument(0);
            ev.setId(UUID.randomUUID());
            return ev;
        });

        anomalyService.analyzeBatchAnomalies("MC-2026-00001");

        ArgumentCaptor<Object> payloadCaptor = ArgumentCaptor.forClass(Object.class);
        verify(sseService).broadcast(eq("ANOMALY_DETECTED"), payloadCaptor.capture());
        assertThat(payloadCaptor.getValue()).isInstanceOf(AnomalyResponse.class);
        assertThat(((AnomalyResponse) payloadCaptor.getValue()).getBatchId()).isEqualTo("MC-2026-00001");
    }

    @Test
    void getAnomaliesScopesNonAdminUsersToTheirOrganization() {
        UUID orgId = UUID.randomUUID();
        Organization org = Organization.builder().id(orgId).name("Apex").type(OrgType.MANUFACTURER).build();
        User distUser = User.builder().id(UUID.randomUUID()).role(Role.MANUFACTURER).organization(org).build();

        when(anomalyRepository.findByOrganizationIdOrderByCreatedAtDesc(eq(orgId), any(Pageable.class)))
                .thenReturn(new PageImpl<>(Collections.emptyList()));

        Page<AnomalyResponse> result = anomalyService.getAnomalies(distUser, Pageable.unpaged());
        assertThat(result).isEmpty();
        verify(anomalyRepository).findByOrganizationIdOrderByCreatedAtDesc(eq(orgId), any(Pageable.class));
        verify(anomalyRepository, never()).findAllByOrderByCreatedAtDesc(any(Pageable.class));
    }
}
