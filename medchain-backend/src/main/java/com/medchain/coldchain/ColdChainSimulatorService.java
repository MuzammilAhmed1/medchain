package com.medchain.coldchain;

import com.medchain.auth.User;
import com.medchain.batch.BatchRepository;
import com.medchain.batch.MedicineBatch;
import com.medchain.coldchain.dto.ColdChainSimulationResponse;
import com.medchain.coldchain.dto.CreateReadingRequest;
import com.medchain.coldchain.dto.StartSimulationRequest;
import com.medchain.common.exception.BadRequestException;
import com.medchain.common.exception.ResourceNotFoundException;
import com.medchain.events.SseService;
import com.medchain.tracking.TrackingLocation;
import com.medchain.tracking.TrackingLocationRepository;
import com.medchain.transfer.Transfer;
import com.medchain.transfer.TransferRepository;
import com.medchain.transfer.TransferStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Random;
import java.util.Set;

@Service
@RequiredArgsConstructor
@Slf4j
public class ColdChainSimulatorService {

    private static final int MAX_RETAINED_SIMULATED_READINGS = 300;
    private static final Set<String> VALID_MODES = Set.of("NORMAL", "TEMP_BREACH", "HUMIDITY_BREACH", "CRITICAL");

    private final ColdChainSimulationRepository simulationRepository;
    private final ColdChainReadingRepository readingRepository;
    private final BatchRepository batchRepository;
    private final TransferRepository transferRepository;
    private final TrackingLocationRepository trackingLocationRepository;
    private final ColdChainService coldChainService;
    private final SseService sseService;
    private final Random random = new Random();

    @Scheduled(fixedDelay = 5000)
    @Transactional
    public void tickActiveSimulations() {
        List<ColdChainSimulation> running = simulationRepository.findByStatus("RUNNING");
        Instant now = Instant.now();

        for (ColdChainSimulation sim : running) {
            try {
                if (sim.getLastTickAt() != null
                        && Duration.between(sim.getLastTickAt(), now).getSeconds() < Math.max(5, sim.getIntervalSeconds())) {
                    continue;
                }
                executeTick(sim, now);
            } catch (Exception e) {
                log.warn("Cold-chain simulator tick failed for batch {}: {}",
                        sim.getBatch() != null ? sim.getBatch().getId() : "unknown", e.getMessage());
            }
        }
    }

    @Transactional
    public ColdChainSimulationResponse startSimulation(String batchId, StartSimulationRequest req, User currentUser) {
        MedicineBatch batch = batchRepository.findById(batchId)
                .orElseThrow(() -> new ResourceNotFoundException("MedicineBatch", "id", batchId));
        coldChainService.ensureBatchAccess(batch, currentUser);

        String mode = normalizeMode(req != null ? req.getConditionMode() : null);
        double minT = req != null && req.getMinTemp() != null ? req.getMinTemp() : batch.effectiveMinTemp();
        double maxT = req != null && req.getMaxTemp() != null ? req.getMaxTemp() : batch.effectiveMaxTemp();
        double minH = req != null && req.getMinHumidity() != null ? req.getMinHumidity() : batch.effectiveMinHumidity();
        double maxH = req != null && req.getMaxHumidity() != null ? req.getMaxHumidity() : batch.effectiveMaxHumidity();
        if (minT >= maxT || minH >= maxH) {
            throw new BadRequestException("Minimum storage thresholds must be less than maximum thresholds.");
        }

        int intervalSec = req != null && req.getIntervalSeconds() != null
                ? Math.max(5, Math.min(60, req.getIntervalSeconds()))
                : 8;

        String shipmentNum = req != null && req.getShipmentNumber() != null && !req.getShipmentNumber().isBlank()
                ? req.getShipmentNumber().trim()
                : resolveActiveShipmentNumber(batch);

        ColdChainSimulation sim = simulationRepository.findByBatchId(batchId)
                .orElseGet(() -> ColdChainSimulation.builder()
                        .batch(batch)
                        .organization(batch.getCurrentOwner())
                        .build());

        sim.setOrganization(batch.getCurrentOwner());
        sim.setStatus("RUNNING");
        sim.setConditionMode(mode);
        sim.setSensorId(req != null && req.getSensorId() != null && !req.getSensorId().isBlank()
                ? req.getSensorId().trim()
                : "SIM-" + batchId);
        sim.setShipmentNumber(shipmentNum);
        sim.setIntervalSeconds(intervalSec);
        sim.setMinTemp(minT);
        sim.setMaxTemp(maxT);
        sim.setMinHumidity(minH);
        sim.setMaxHumidity(maxH);
        sim.setStartedAt(Instant.now());
        sim.setUpdatedAt(Instant.now());

        sim = simulationRepository.save(sim);
        executeTick(sim, Instant.now());

        ColdChainSimulationResponse response = ColdChainSimulationResponse.from(sim);
        sseService.broadcast("SIMULATION_UPDATED", response);
        return response;
    }

    @Transactional
    public ColdChainSimulationResponse pauseSimulation(String batchId, User currentUser) {
        ColdChainSimulation sim = getOwnedSimulation(batchId, currentUser);
        sim.setStatus("PAUSED");
        sim.setUpdatedAt(Instant.now());
        ColdChainSimulationResponse resp = ColdChainSimulationResponse.from(simulationRepository.save(sim));
        sseService.broadcast("SIMULATION_UPDATED", resp);
        return resp;
    }

    @Transactional
    public ColdChainSimulationResponse resumeSimulation(String batchId, User currentUser) {
        ColdChainSimulation sim = getOwnedSimulation(batchId, currentUser);
        sim.setStatus("RUNNING");
        sim.setUpdatedAt(Instant.now());
        sim = simulationRepository.save(sim);
        executeTick(sim, Instant.now());
        ColdChainSimulationResponse resp = ColdChainSimulationResponse.from(sim);
        sseService.broadcast("SIMULATION_UPDATED", resp);
        return resp;
    }

    @Transactional
    public ColdChainSimulationResponse stopSimulation(String batchId, User currentUser) {
        ColdChainSimulation sim = getOwnedSimulation(batchId, currentUser);
        sim.setStatus("STOPPED");
        sim.setUpdatedAt(Instant.now());
        ColdChainSimulationResponse resp = ColdChainSimulationResponse.from(simulationRepository.save(sim));
        sseService.broadcast("SIMULATION_UPDATED", resp);
        return resp;
    }

    @Transactional
    public ColdChainSimulationResponse changeConditionMode(String batchId, String mode, User currentUser) {
        ColdChainSimulation sim = simulationRepository.findByBatchId(batchId)
                .orElseGet(() -> {
                    MedicineBatch batch = batchRepository.findById(batchId)
                            .orElseThrow(() -> new ResourceNotFoundException("MedicineBatch", "id", batchId));
                    coldChainService.ensureBatchAccess(batch, currentUser);
                    return simulationRepository.save(ColdChainSimulation.builder()
                            .batch(batch)
                            .organization(batch.getCurrentOwner())
                            .sensorId("SIM-" + batchId)
                            .minTemp(batch.effectiveMinTemp())
                            .maxTemp(batch.effectiveMaxTemp())
                            .minHumidity(batch.effectiveMinHumidity())
                            .maxHumidity(batch.effectiveMaxHumidity())
                            .build());
                });
        coldChainService.ensureBatchAccess(sim.getBatch(), currentUser);

        sim.setConditionMode(normalizeMode(mode));
        sim.setStatus("RUNNING");
        sim.setUpdatedAt(Instant.now());
        sim = simulationRepository.save(sim);
        executeTick(sim, Instant.now());

        ColdChainSimulationResponse resp = ColdChainSimulationResponse.from(sim);
        sseService.broadcast("SIMULATION_UPDATED", resp);
        return resp;
    }

    @Transactional
    public ColdChainSimulationResponse resetSimulation(String batchId, User currentUser) {
        MedicineBatch batch = batchRepository.findById(batchId)
                .orElseThrow(() -> new ResourceNotFoundException("MedicineBatch", "id", batchId));
        coldChainService.ensureBatchAccess(batch, currentUser);

        ColdChainSimulation sim = simulationRepository.findByBatchId(batchId)
                .orElseGet(() -> ColdChainSimulation.builder()
                        .batch(batch)
                        .organization(batch.getCurrentOwner())
                        .build());

        sim.setStatus("STOPPED");
        sim.setConditionMode("NORMAL");
        sim.setMinTemp(batch.effectiveMinTemp());
        sim.setMaxTemp(batch.effectiveMaxTemp());
        sim.setMinHumidity(batch.effectiveMinHumidity());
        sim.setMaxHumidity(batch.effectiveMaxHumidity());
        sim.setTickCount(0);
        sim.setExcursionSeconds(0);
        sim.setConsecutiveBreachCount(0);
        sim.setLatestTemperature(null);
        sim.setLatestHumidity(null);
        sim.setSensorHealthStatus("SAFE");
        sim.setLastTickAt(null);
        sim.setUpdatedAt(Instant.now());

        List<ColdChainReading> simReadings = readingRepository.findByBatchIdOrderByRecordedAtAsc(batchId).stream()
                .filter(r -> r.getSimulated() == null || r.getSimulated())
                .toList();
        if (!simReadings.isEmpty()) {
            readingRepository.deleteAll(simReadings);
        }

        ColdChainSimulationResponse resp = ColdChainSimulationResponse.from(simulationRepository.save(sim));
        sseService.broadcast("SIMULATION_UPDATED", resp);
        return resp;
    }

    @Transactional(readOnly = true)
    public ColdChainSimulationResponse getSimulation(String batchId, User currentUser) {
        MedicineBatch batch = batchRepository.findById(batchId)
                .orElseThrow(() -> new ResourceNotFoundException("MedicineBatch", "id", batchId));
        coldChainService.ensureBatchAccess(batch, currentUser);

        return simulationRepository.findByBatchId(batchId)
                .map(ColdChainSimulationResponse::from)
                .orElseGet(() -> ColdChainSimulationResponse.builder()
                        .batchId(batch.getId())
                        .shipmentNumber(resolveActiveShipmentNumber(batch))
                        .sensorId("SIM-" + batch.getId())
                        .status("STOPPED")
                        .conditionMode("NORMAL")
                        .intervalSeconds(8)
                        .minTemp(batch.effectiveMinTemp())
                        .maxTemp(batch.effectiveMaxTemp())
                        .minHumidity(batch.effectiveMinHumidity())
                        .maxHumidity(batch.effectiveMaxHumidity())
                        .sensorHealthStatus("SAFE")
                        .simulated(true)
                        .build());
    }

    @Transactional(readOnly = true)
    public List<ColdChainSimulationResponse> listSimulations(User currentUser) {
        return simulationRepository.findAll().stream()
                .filter(s -> coldChainService.isBatchAccessible(s.getBatch(), currentUser))
                .map(ColdChainSimulationResponse::from)
                .toList();
    }

    protected void executeTick(ColdChainSimulation sim, Instant now) {
        MedicineBatch batch = sim.getBatch();
        double minT = batch.effectiveMinTemp();
        double maxT = batch.effectiveMaxTemp();
        double minH = batch.effectiveMinHumidity();
        double maxH = batch.effectiveMaxHumidity();
        sim.setMinTemp(minT);
        sim.setMaxTemp(maxT);
        sim.setMinHumidity(minH);
        sim.setMaxHumidity(maxH);

        double[] values = computeNextReading(sim);
        double nextTemp = values[0];
        double nextHum = values[1];

        String activeShipment = resolveActiveShipmentNumber(batch);
        if (activeShipment != null) {
            sim.setShipmentNumber(activeShipment);
        }
        String locationLabel = resolveShipmentLocationLabel(batch, sim.getShipmentNumber());

        CreateReadingRequest req = new CreateReadingRequest();
        req.setBatchId(batch.getId());
        req.setDeviceId(sim.getSensorId());
        req.setTemperature(nextTemp);
        req.setHumidity(nextHum);
        req.setLocation(locationLabel);
        req.setShipmentNumber(sim.getShipmentNumber());
        req.setSimulated(true);
        req.setRecordedAt(now);

        var recorded = coldChainService.recordReading(req);

        boolean breached = !"SAFE".equals(recorded.getSensorStatus());
        sim.setLatestTemperature(nextTemp);
        sim.setLatestHumidity(nextHum);
        sim.setSensorHealthStatus(recorded.getSensorStatus());
        sim.setTickCount(sim.getTickCount() + 1);
        if (breached) {
            sim.setConsecutiveBreachCount(sim.getConsecutiveBreachCount() + 1);
            sim.setExcursionSeconds(sim.getExcursionSeconds() + Math.max(5, sim.getIntervalSeconds()));
        } else {
            sim.setConsecutiveBreachCount(0);
        }
        sim.setLastTickAt(now);
        sim.setUpdatedAt(now);
        simulationRepository.save(sim);

        enforceRetention(batch.getId());
    }

    private double[] computeNextReading(ColdChainSimulation sim) {
        double midT = (sim.getMinTemp() + sim.getMaxTemp()) / 2.0;
        double halfRangeT = Math.max(0.5, (sim.getMaxTemp() - sim.getMinTemp()) / 2.0);
        double midH = (sim.getMinHumidity() + sim.getMaxHumidity()) / 2.0;
        double jitterT = (random.nextDouble() - 0.5) * 0.6;
        double jitterH = (random.nextDouble() - 0.5) * 2.5;

        double targetT;
        double targetH;
        switch (sim.getConditionMode()) {
            case "TEMP_BREACH" -> {
                targetT = sim.getMaxTemp() + 3.2 + (random.nextDouble() * 1.4);
                targetH = midH + jitterH;
            }
            case "HUMIDITY_BREACH" -> {
                targetT = midT + jitterT;
                targetH = sim.getMaxHumidity() + 14.0 + (random.nextDouble() * 6.0);
            }
            case "CRITICAL" -> {
                targetT = sim.getMaxTemp() + 8.5 + (random.nextDouble() * 2.5);
                targetH = sim.getMaxHumidity() + 20.0 + (random.nextDouble() * 5.0);
            }
            default -> {
                targetT = midT + Math.min(halfRangeT * 0.45, Math.max(-halfRangeT * 0.45, jitterT));
                targetH = midH + jitterH;
            }
        }

        double roundedT = Math.round(targetT * 10.0) / 10.0;
        double roundedH = Math.round(Math.max(5.0, Math.min(99.0, targetH)) * 10.0) / 10.0;
        return new double[]{roundedT, roundedH};
    }

    private void enforceRetention(String batchId) {
        List<ColdChainReading> all = readingRepository.findByBatchIdOrderByRecordedAtAsc(batchId);
        List<ColdChainReading> simulatedOnly = all.stream()
                .filter(r -> r.getSimulated() == null || r.getSimulated())
                .toList();
        if (simulatedOnly.size() > MAX_RETAINED_SIMULATED_READINGS) {
            int excess = simulatedOnly.size() - MAX_RETAINED_SIMULATED_READINGS;
            readingRepository.deleteAll(simulatedOnly.subList(0, excess));
        }
    }

    private ColdChainSimulation getOwnedSimulation(String batchId, User currentUser) {
        ColdChainSimulation sim = simulationRepository.findByBatchId(batchId)
                .orElseThrow(() -> new ResourceNotFoundException("ColdChainSimulation", "batchId", batchId));
        coldChainService.ensureBatchAccess(sim.getBatch(), currentUser);
        return sim;
    }

    private String normalizeMode(String mode) {
        if (mode == null || mode.isBlank()) return "NORMAL";
        String upper = mode.trim().toUpperCase();
        if (!VALID_MODES.contains(upper)) {
            throw new BadRequestException("Unsupported conditionMode: " + mode);
        }
        return upper;
    }

    private String resolveActiveShipmentNumber(MedicineBatch batch) {
        List<Transfer> transfers = transferRepository.findAllByBatchOrderByInitiatedAtAsc(batch);
        return transfers.stream()
                .filter(t -> t.getStatus() == TransferStatus.IN_TRANSIT || t.getStatus() == TransferStatus.INITIATED)
                .map(Transfer::getShipmentNumber)
                .reduce((first, second) -> second)
                .orElse(null);
    }

    private String resolveShipmentLocationLabel(MedicineBatch batch, String shipmentNumber) {
        List<Transfer> transfers = transferRepository.findAllByBatchOrderByInitiatedAtAsc(batch);
        Transfer active = transfers.stream()
                .filter(t -> t.getStatus() == TransferStatus.IN_TRANSIT || t.getStatus() == TransferStatus.INITIATED)
                .reduce((first, second) -> second)
                .orElse(null);
        if (active == null) {
            return batch.getCurrentOwner().getName() + " Storage Facility (Simulated)";
        }
        TrackingLocation latestLoc = trackingLocationRepository.findFirstByTransferOrderByRecordedAtDesc(active).orElse(null);
        if (latestLoc != null) {
            return String.format("In Transit %s (%.4f, %.4f)", active.getShipmentNumber(), latestLoc.getLatitude(), latestLoc.getLongitude());
        }
        return "In Transit (" + active.getFromOrg().getName() + " → " + active.getToOrg().getName() + ")";
    }
}
