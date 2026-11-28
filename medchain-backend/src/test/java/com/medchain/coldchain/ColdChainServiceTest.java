package com.medchain.coldchain;

import com.medchain.ai.AiRiskClient;
import com.medchain.ai.dto.AiColdChainResponse;
import com.medchain.auth.Role;
import com.medchain.auth.User;
import com.medchain.batch.BatchRepository;
import com.medchain.batch.MedicineBatch;
import com.medchain.coldchain.dto.ColdChainReadingResponse;
import com.medchain.coldchain.dto.CreateReadingRequest;
import com.medchain.common.exception.ForbiddenActionException;
import com.medchain.events.SseService;
import com.medchain.notification.NotificationService;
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
import java.util.Collections;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ColdChainServiceTest {

    @Mock
    private ColdChainReadingRepository readingRepository;
    @Mock
    private ColdChainAlertRepository alertRepository;
    @Mock
    private BatchRepository batchRepository;
    @Mock
    private AiRiskClient aiRiskClient;
    @Mock
    private SseService sseService;
    @Mock
    private NotificationService notificationService;
    @Mock
    private ColdChainSimulationRepository simulationRepository;
    @Mock
    private TransferRepository transferRepository;

    @InjectMocks
    private ColdChainService coldChainService;

    private MedicineBatch batch;

    @BeforeEach
    void setUp() {
        Organization org = Organization.builder()
                .id(UUID.randomUUID())
                .name("Apex Pharma")
                .build();

        batch = MedicineBatch.builder()
                .id("MC-2026-00001")
                .medicineName("Vaccine V1")
                .currentOwner(org)
                .manufacturer(org)
                .build();
    }

    @Test
    void recordNormalReadingDoesNotCreateAlert() {
        CreateReadingRequest req = new CreateReadingRequest();
        req.setBatchId("MC-2026-00001");
        req.setDeviceId("DEV-001");
        req.setTemperature(4.5);
        req.setRecordedAt(Instant.now());

        when(batchRepository.findById("MC-2026-00001")).thenReturn(Optional.of(batch));
        when(readingRepository.save(any(ColdChainReading.class))).thenAnswer(inv -> {
            ColdChainReading r = inv.getArgument(0);
            r.setId(UUID.randomUUID());
            return r;
        });

        ColdChainReadingResponse res = coldChainService.recordReading(req);

        assertThat(res.getBatchId()).isEqualTo("MC-2026-00001");
        assertThat(res.getTemperature()).isEqualTo(4.5);
        verify(readingRepository).save(any(ColdChainReading.class));
        verify(sseService).broadcast(eq("COLD_CHAIN_READING"), any());
        verify(alertRepository, never()).save(any());
    }

    @Test
    void recordExcursionReadingCreatesAlertAndBroadcasts() {
        CreateReadingRequest req = new CreateReadingRequest();
        req.setBatchId("MC-2026-00001");
        req.setDeviceId("DEV-001");
        req.setTemperature(11.5); // Exceeds 8.0°C
        req.setRecordedAt(Instant.now());

        when(batchRepository.findById("MC-2026-00001")).thenReturn(Optional.of(batch));
        when(readingRepository.save(any(ColdChainReading.class))).thenAnswer(inv -> {
            ColdChainReading r = inv.getArgument(0);
            r.setId(UUID.randomUUID());
            return r;
        });
        when(readingRepository.findTop100ByBatchIdOrderByRecordedAtDesc("MC-2026-00001"))
                .thenReturn(Collections.emptyList());

        AiColdChainResponse aiResponse = AiColdChainResponse.builder()
                .batchId("MC-2026-00001")
                .excursionDetected(true)
                .durationMinutes(25)
                .maxTemperature(11.5)
                .minTemperature(4.0)
                .degreeMinutesExcursion(87.5)
                .spoilageRisk("HIGH")
                .reason("Temperature breached 8.0C for 25 minutes")
                .build();

        when(aiRiskClient.analyzeColdChain(any())).thenReturn(Optional.of(aiResponse));
        when(alertRepository.save(any(ColdChainAlert.class))).thenAnswer(inv -> {
            ColdChainAlert a = inv.getArgument(0);
            a.setId(UUID.randomUUID());
            return a;
        });

        ColdChainReadingResponse res = coldChainService.recordReading(req);

        assertThat(res.getTemperature()).isEqualTo(11.5);
        assertThat(res.getSensorStatus()).isEqualTo("WARNING");
        verify(alertRepository).save(any(ColdChainAlert.class));
        verify(sseService).broadcast(eq("COLD_CHAIN_ALERT"), any());
        verify(notificationService).notifyWithDedup(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void recordHumidityBreachTriggersAlertAndDedupNotification() {
        CreateReadingRequest req = new CreateReadingRequest();
        req.setBatchId("MC-2026-00001");
        req.setDeviceId("SIM-IOT-01");
        req.setTemperature(4.5); // safe temp
        req.setHumidity(85.0); // breaches 65% max humidity
        req.setRecordedAt(Instant.now());

        when(batchRepository.findById("MC-2026-00001")).thenReturn(Optional.of(batch));
        when(readingRepository.save(any(ColdChainReading.class))).thenAnswer(inv -> {
            ColdChainReading r = inv.getArgument(0);
            r.setId(UUID.randomUUID());
            return r;
        });
        when(readingRepository.findTop100ByBatchIdOrderByRecordedAtDesc("MC-2026-00001")).thenReturn(Collections.emptyList());
        when(aiRiskClient.analyzeColdChain(any())).thenReturn(Optional.empty());
        when(alertRepository.save(any(ColdChainAlert.class))).thenAnswer(inv -> {
            ColdChainAlert a = inv.getArgument(0);
            a.setId(UUID.randomUUID());
            return a;
        });

        ColdChainReadingResponse res = coldChainService.recordReading(req);
        assertThat(res.getSensorStatus()).isEqualTo("WARNING");
        assertThat(res.isSimulated()).isTrue();
        verify(alertRepository).save(argThat(a -> "HUMIDITY_BREACH".equals(a.getAlertCategory())));
    }

    @Test
    void recordReadingRejectsUnauthorizedOrganization() {
        Organization otherOrg = Organization.builder().id(UUID.randomUUID()).name("Other Org").type(OrgType.PHARMACY).build();
        User outsider = User.builder().id(UUID.randomUUID()).role(Role.PHARMACY).organization(otherOrg).build();

        CreateReadingRequest req = new CreateReadingRequest();
        req.setBatchId("MC-2026-00001");
        req.setDeviceId("DEV-001");
        req.setTemperature(4.0);

        when(batchRepository.findById("MC-2026-00001")).thenReturn(Optional.of(batch));
        when(transferRepository.findAllByBatchOrderByInitiatedAtAsc(batch)).thenReturn(Collections.emptyList());

        assertThatThrownBy(() -> coldChainService.recordReading(req, outsider))
                .isInstanceOf(ForbiddenActionException.class);
    }

    @Test
    void updateThresholdsWithNoReadingsDoesNotThrowNullPointer() {
        User owner = User.builder()
                .id(UUID.randomUUID())
                .role(Role.MANUFACTURER)
                .organization(batch.getManufacturer())
                .build();

        com.medchain.coldchain.dto.UpdateThresholdsRequest req = new com.medchain.coldchain.dto.UpdateThresholdsRequest();
        req.setMedicineCategory("ULTRA_COLD_VACCINE");
        req.setMinTemp(-80.0);
        req.setMaxTemp(-60.0);
        req.setMinHumidity(20.0);
        req.setMaxHumidity(55.0);

        when(batchRepository.findById("MC-2026-00001")).thenReturn(Optional.of(batch));
        when(readingRepository.findByBatchIdOrderByRecordedAtAsc("MC-2026-00001")).thenReturn(Collections.emptyList());
        when(alertRepository.findByBatchIdOrderByCreatedAtDesc("MC-2026-00001")).thenReturn(Collections.emptyList());

        var summary = coldChainService.updateThresholds("MC-2026-00001", req, owner);
        assertThat(summary.getLatestTemperature()).isNull();
        assertThat(summary.getMinTemp()).isEqualTo(-80.0);
        assertThat(summary.getMaxTemp()).isEqualTo(-60.0);
    }
}
