package com.medchain.prediction;

import com.medchain.ai.AiRiskClient;
import com.medchain.ai.dto.AiDemandResponse;
import com.medchain.auth.Role;
import com.medchain.auth.User;
import com.medchain.batch.BatchRepository;
import com.medchain.batch.BatchStatus;
import com.medchain.batch.MedicineBatch;
import com.medchain.common.exception.ForbiddenActionException;
import com.medchain.notification.NotificationService;
import com.medchain.org.OrgType;
import com.medchain.org.Organization;
import com.medchain.org.OrganizationRepository;
import com.medchain.prediction.dto.DemandPredictionResponse;
import com.medchain.transfer.TransferRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class PredictionServiceTest {

    @Mock
    private BatchRepository batchRepository;
    @Mock
    private TransferRepository transferRepository;
    @Mock
    private OrganizationRepository organizationRepository;
    @Mock
    private DemandPredictionRepository demandPredictionRepository;
    @Mock
    private ExpiryPredictionRepository expiryPredictionRepository;
    @Mock
    private AiRiskClient aiRiskClient;
    @Mock
    private NotificationService notificationService;

    @InjectMocks
    private PredictionService predictionService;

    @Test
    void nonAdminCannotRequestAnotherOrganizationsForecast() {
        Organization myOrg = Organization.builder().id(UUID.randomUUID()).name("Apex").type(OrgType.MANUFACTURER).build();
        User mfgUser = User.builder().id(UUID.randomUUID()).role(Role.MANUFACTURER).organization(myOrg).build();

        assertThatThrownBy(() -> predictionService.forecastDemand(mfgUser, null, UUID.randomUUID(), 30))
                .isInstanceOf(ForbiddenActionException.class);
    }

    @Test
    void forecastDemandGeneratesOptimizationRecommendationsAndShortageAlert() {
        Organization org = Organization.builder().id(UUID.randomUUID()).name("Apex").type(OrgType.MANUFACTURER).build();
        User mfgUser = User.builder().id(UUID.randomUUID()).role(Role.MANUFACTURER).organization(org).build();
        MedicineBatch batch = MedicineBatch.builder()
                .id("MC-2026-00001")
                .medicineName("Insulin")
                .manufacturer(org)
                .currentOwner(org)
                .status(BatchStatus.CREATED)
                .quantity(50)
                .expiryDate(LocalDate.now().plusDays(40))
                .createdAt(Instant.now().minusSeconds(86400))
                .build();

        AiDemandResponse aiResp = AiDemandResponse.builder()
                .medicineName("Insulin")
                .currentStock(50)
                .predictedDemand7d(60)
                .predictedDemand30d(250)
                .predictedDemand90d(750)
                .recommendedStock(300)
                .shortageRisk(true)
                .overstockRisk(false)
                .confidence(0.75)
                .modelType("linear-trend-regression-v1.0")
                .sampleCount(5)
                .hasSufficientData(true)
                .trendDirection("RISING")
                .daysOfSupply(6.0)
                .reorderQuantity(250)
                .surplusQuantity(0)
                .dataUsedSummary("5 movements")
                .isEstimated(true)
                .recommendations(List.of(AiDemandResponse.RecommendationDto.builder()
                        .actionType("REORDER_MEDICINE")
                        .priority("CRITICAL")
                        .title("Reorder 250 units")
                        .rationale("Low days of cover")
                        .suggestedUnits(250)
                        .build()))
                .series(List.of(AiDemandResponse.SeriesPointDto.builder().label("+30d").predictedDemand(250).build()))
                .build();

        when(batchRepository.findAllByManufacturerOrCurrentOwnerOrderByCreatedAtDesc(org, org)).thenReturn(List.of(batch));
        when(transferRepository.findAllByFromOrgOrToOrgOrderByInitiatedAtDesc(org, org)).thenReturn(Collections.emptyList());
        when(transferRepository.findAllByBatchOrderByInitiatedAtAsc(batch)).thenReturn(Collections.emptyList());
        when(aiRiskClient.predictDemand(any())).thenReturn(Optional.of(aiResp));
        when(demandPredictionRepository.save(any(DemandPredictionRecord.class))).thenAnswer(inv -> {
            DemandPredictionRecord rec = inv.getArgument(0);
            rec.setId(UUID.randomUUID());
            return rec;
        });

        List<DemandPredictionResponse> res = predictionService.forecastDemand(mfgUser, null, null, 30);
        assertThat(res).hasSize(1);
        assertThat(res.get(0).isShortageRisk()).isTrue();
        assertThat(res.get(0).getReorderQuantity()).isEqualTo(250);
        assertThat(res.get(0).getRecommendations()).hasSize(1);
        assertThat(res.get(0).getSeries()).hasSize(1);
        verify(notificationService).notifyWithDedup(any(), any(), any(), eq("HIGH"), eq("AI_RISK"), any(), any(), any(), any(), any(), eq(org), any());
    }
}
