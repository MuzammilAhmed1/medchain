package com.medchain.coldchain;

import com.medchain.auth.Role;
import com.medchain.auth.User;
import com.medchain.batch.BatchRepository;
import com.medchain.batch.MedicineBatch;
import com.medchain.coldchain.dto.ColdChainReadingResponse;
import com.medchain.coldchain.dto.ColdChainSimulationResponse;
import com.medchain.coldchain.dto.StartSimulationRequest;
import com.medchain.common.exception.ForbiddenActionException;
import com.medchain.events.SseService;
import com.medchain.org.OrgType;
import com.medchain.org.Organization;
import com.medchain.tracking.TrackingLocationRepository;
import com.medchain.transfer.TransferRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Collections;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class ColdChainSimulatorServiceTest {

    @Mock
    private ColdChainSimulationRepository simulationRepository;
    @Mock
    private ColdChainReadingRepository readingRepository;
    @Mock
    private BatchRepository batchRepository;
    @Mock
    private TransferRepository transferRepository;
    @Mock
    private TrackingLocationRepository trackingLocationRepository;
    @Mock
    private ColdChainService coldChainService;
    @Mock
    private SseService sseService;

    @InjectMocks
    private ColdChainSimulatorService simulatorService;

    private Organization org;
    private User user;
    private MedicineBatch batch;

    @BeforeEach
    void setUp() {
        org = Organization.builder().id(UUID.randomUUID()).name("Apex Pharma").type(OrgType.MANUFACTURER).build();
        user = User.builder().id(UUID.randomUUID()).role(Role.MANUFACTURER).organization(org).build();
        batch = MedicineBatch.builder()
                .id("MC-2026-00001")
                .medicineName("Vaccine V1")
                .manufacturer(org)
                .currentOwner(org)
                .minPermittedTemp(2.0)
                .maxPermittedTemp(8.0)
                .minPermittedHumidity(30.0)
                .maxPermittedHumidity(65.0)
                .build();
    }

    @Test
    void startAndPauseSimulationTracksTicksAndSimulatedFlag() {
        when(batchRepository.findById("MC-2026-00001")).thenReturn(Optional.of(batch));
        when(transferRepository.findAllByBatchOrderByInitiatedAtAsc(batch)).thenReturn(Collections.emptyList());
        when(simulationRepository.findByBatchId("MC-2026-00001")).thenReturn(Optional.empty());
        when(simulationRepository.save(any(ColdChainSimulation.class))).thenAnswer(inv -> {
            ColdChainSimulation s = inv.getArgument(0);
            if (s.getId() == null) s.setId(UUID.randomUUID());
            return s;
        });
        when(coldChainService.recordReading(any())).thenReturn(ColdChainReadingResponse.builder()
                .id(UUID.randomUUID())
                .batchId("MC-2026-00001")
                .temperature(4.8)
                .humidity(48.0)
                .sensorStatus("SAFE")
                .simulated(true)
                .build());
        when(readingRepository.findByBatchIdOrderByRecordedAtAsc("MC-2026-00001")).thenReturn(Collections.emptyList());

        StartSimulationRequest req = new StartSimulationRequest();
        req.setConditionMode("NORMAL");
        req.setIntervalSeconds(10);

        ColdChainSimulationResponse started = simulatorService.startSimulation("MC-2026-00001", req, user);
        assertThat(started.getStatus()).isEqualTo("RUNNING");
        assertThat(started.isSimulated()).isTrue();
        assertThat(started.getTickCount()).isEqualTo(1);
        assertThat(started.getSensorHealthStatus()).isEqualTo("SAFE");

        ColdChainSimulation simEntity = ColdChainSimulation.builder().id(started.getId()).batch(batch).status("RUNNING").build();
        when(simulationRepository.findByBatchId("MC-2026-00001")).thenReturn(Optional.of(simEntity));

        ColdChainSimulationResponse paused = simulatorService.pauseSimulation("MC-2026-00001", user);
        assertThat(paused.getStatus()).isEqualTo("PAUSED");
    }

    @Test
    void startSimulationRejectsUnauthorizedUser() {
        when(batchRepository.findById("MC-2026-00001")).thenReturn(Optional.of(batch));
        doThrow(new ForbiddenActionException("Unauthorized")).when(coldChainService).ensureBatchAccess(batch, user);

        assertThatThrownBy(() -> simulatorService.startSimulation("MC-2026-00001", null, user))
                .isInstanceOf(ForbiddenActionException.class);
    }
}
