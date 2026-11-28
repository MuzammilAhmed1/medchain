package com.medchain.coldchain;

import com.medchain.ai.AiRiskClient;
import com.medchain.ai.dto.AiColdChainRequest;
import com.medchain.ai.dto.AiColdChainResponse;
import com.medchain.ai.dto.ColdChainSensorPointDto;
import com.medchain.auth.Role;
import com.medchain.auth.User;
import com.medchain.batch.BatchRepository;
import com.medchain.batch.MedicineBatch;
import com.medchain.coldchain.dto.*;
import com.medchain.common.exception.BadRequestException;
import com.medchain.common.exception.ForbiddenActionException;
import com.medchain.common.exception.ResourceNotFoundException;
import com.medchain.events.SseService;
import com.medchain.notification.Notification;
import com.medchain.notification.NotificationService;
import com.medchain.transfer.Transfer;
import com.medchain.transfer.TransferRepository;
import com.medchain.transfer.TransferStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class ColdChainService {

    private static final Duration ALERT_COOLDOWN = Duration.ofMinutes(5);

    private final ColdChainReadingRepository readingRepository;
    private final ColdChainAlertRepository alertRepository;
    private final BatchRepository batchRepository;
    private final AiRiskClient aiRiskClient;
    private final SseService sseService;
    private final NotificationService notificationService;
    private final ColdChainSimulationRepository simulationRepository;
    private final TransferRepository transferRepository;

    @Transactional
    public ColdChainReadingResponse recordReading(CreateReadingRequest request) {
        return recordReading(request, null);
    }

    @Transactional
    public ColdChainReadingResponse recordReading(CreateReadingRequest request, User currentUser) {
        MedicineBatch batch = batchRepository.findById(request.getBatchId())
                .orElseThrow(() -> new ResourceNotFoundException("MedicineBatch", "id", request.getBatchId()));
        ensureBatchAccess(batch, currentUser);

        double minT = batch.effectiveMinTemp();
        double maxT = batch.effectiveMaxTemp();
        double minH = batch.effectiveMinHumidity();
        double maxH = batch.effectiveMaxHumidity();

        boolean tempBreach = request.getTemperature() < minT || request.getTemperature() > maxT;
        boolean humBreach = request.getHumidity() != null
                && (request.getHumidity() < minH || request.getHumidity() > maxH);

        boolean severeTemp = tempBreach
                && (request.getTemperature() >= maxT + 5.0 || request.getTemperature() <= minT - 3.0);
        String sensorStatus = severeTemp
                ? "CRITICAL"
                : ((tempBreach || humBreach) ? "WARNING" : "SAFE");

        boolean isSimulated = request.getSimulated() == null || request.getSimulated();

        ColdChainReading reading = ColdChainReading.builder()
                .batch(batch)
                .deviceId(request.getDeviceId())
                .temperature(request.getTemperature())
                .humidity(request.getHumidity())
                .location(request.getLocation())
                .shipmentNumber(request.getShipmentNumber())
                .sensorStatus(sensorStatus)
                .simulated(isSimulated)
                .minTempSnapshot(minT)
                .maxTempSnapshot(maxT)
                .minHumiditySnapshot(minH)
                .maxHumiditySnapshot(maxH)
                .recordedAt(request.getRecordedAt())
                .build();

        ColdChainReading savedReading = readingRepository.save(reading);
        ColdChainReadingResponse response = ColdChainReadingResponse.from(savedReading);

        log.info("Recorded {} telemetry for batch {}: temp={}°C, humidity={}%, status={}, device={}",
                isSimulated ? "SIMULATED" : "LIVE",
                batch.getId(), request.getTemperature(), request.getHumidity(), sensorStatus, request.getDeviceId());

        sseService.broadcast("COLD_CHAIN_READING", response);

        if (tempBreach || humBreach) {
            handleExcursion(batch, savedReading, minT, maxT, minH, maxH, tempBreach, humBreach, isSimulated);
        }

        return response;
    }

    private void handleExcursion(
            MedicineBatch batch,
            ColdChainReading latestReading,
            double minT,
            double maxT,
            double minH,
            double maxH,
            boolean tempBreach,
            boolean humBreach,
            boolean isSimulated
    ) {
        List<ColdChainReading> recent = readingRepository.findTop100ByBatchIdOrderByRecordedAtDesc(batch.getId());
        List<ColdChainSensorPointDto> dtos = recent.stream()
                .map(r -> ColdChainSensorPointDto.builder()
                        .timestamp(r.getRecordedAt())
                        .temperature(r.getTemperature())
                        .humidity(r.getHumidity())
                        .build())
                .collect(Collectors.toList());

        AiColdChainRequest aiReq = AiColdChainRequest.builder()
                .batchId(batch.getId())
                .minPermitted(minT)
                .maxPermitted(maxT)
                .minHumidity(minH)
                .maxHumidity(maxH)
                .readings(dtos)
                .build();

        Optional<AiColdChainResponse> aiResOpt = aiRiskClient.analyzeColdChain(aiReq);

        long recentBreachCount = recent.stream()
                .limit(20)
                .filter(r -> r.getTemperature() < minT || r.getTemperature() > maxT
                        || (r.getHumidity() != null && (r.getHumidity() < minH || r.getHumidity() > maxH)))
                .count();

        ColdChainAlert.AlertSeverity severity = ColdChainAlert.AlertSeverity.HIGH;
        int durationMinutes = 5;
        double excess = tempBreach
                ? (latestReading.getTemperature() > maxT ? latestReading.getTemperature() - maxT : minT - latestReading.getTemperature())
                : 0.0;
        double degreeMinutes = excess * 5.0;

        String alertCategory = determineCategory(tempBreach, humBreach, recentBreachCount, severity);
        String message = buildFallbackExcursionMessage(latestReading, minT, maxT, minH, maxH, tempBreach, humBreach);

        if (aiResOpt.isPresent()) {
            AiColdChainResponse aiRes = aiResOpt.get();
            durationMinutes = Math.max(1, aiRes.getDurationMinutes());
            degreeMinutes = aiRes.getDegreeMinutesExcursion();
            if (aiRes.getReason() != null && !aiRes.getReason().isBlank()) {
                message = aiRes.getReason();
            }
            try {
                severity = ColdChainAlert.AlertSeverity.valueOf(aiRes.getSpoilageRisk());
            } catch (Exception e) {
                severity = ColdChainAlert.AlertSeverity.HIGH;
            }
            alertCategory = determineCategory(tempBreach, humBreach, recentBreachCount, severity);
            if (durationMinutes >= 20 && "TEMPERATURE_BREACH".equals(alertCategory)) {
                alertCategory = "PROLONGED_EXCURSION";
            }
        } else if (latestReading.getTemperature() >= maxT + 5.0 || latestReading.getTemperature() <= minT - 3.0) {
            severity = ColdChainAlert.AlertSeverity.CRITICAL;
            alertCategory = "CRITICAL_EXCURSION";
        } else if (!tempBreach && humBreach) {
            severity = recentBreachCount >= 3 ? ColdChainAlert.AlertSeverity.HIGH : ColdChainAlert.AlertSeverity.MEDIUM;
        }

        if (isSimulated && !message.contains("[SIMULATED]")) {
            message = "[SIMULATED] " + message;
        }

        Instant now = Instant.now();
        Optional<ColdChainAlert> existingOpt = alertRepository
                .findFirstByBatchIdAndAlertCategoryAndIsResolvedFalseOrderByCreatedAtDesc(batch.getId(), alertCategory);

        ColdChainAlert savedAlert;
        if (existingOpt.isPresent()) {
            ColdChainAlert existing = existingOpt.get();
            Instant lastTouch = existing.getLastOccurredAt() != null ? existing.getLastOccurredAt() : existing.getCreatedAt();
            if (Duration.between(lastTouch, now).compareTo(ALERT_COOLDOWN) < 0) {
                existing.setOccurrenceCount((existing.getOccurrenceCount() != null ? existing.getOccurrenceCount() : 1) + 1);
                existing.setLastOccurredAt(now);
                existing.setRecordedTemperature(latestReading.getTemperature());
                existing.setRecordedHumidity(latestReading.getHumidity());
                existing.setDurationMinutes(Math.max(existing.getDurationMinutes(), durationMinutes));
                existing.setDegreeMinutesExcursion(Math.max(existing.getDegreeMinutesExcursion(), degreeMinutes));
                existing.setMessage(message);
                if (severity.ordinal() > existing.getSeverity().ordinal()) {
                    existing.setSeverity(severity);
                }
                savedAlert = alertRepository.save(existing);
                sseService.broadcast("COLD_CHAIN_ALERT", ColdChainAlertResponse.from(savedAlert));
                notifyWithDedup(batch, savedAlert, tempBreach, humBreach);
                return;
            }
        }

        ColdChainAlert alert = ColdChainAlert.builder()
                .batch(batch)
                .severity(severity)
                .alertCategory(alertCategory)
                .status("ACTIVE")
                .message(message)
                .recordedTemperature(latestReading.getTemperature())
                .recordedHumidity(latestReading.getHumidity())
                .minPermitted(minT)
                .maxPermitted(maxT)
                .minHumidity(minH)
                .maxHumidity(maxH)
                .durationMinutes(durationMinutes)
                .degreeMinutesExcursion(degreeMinutes)
                .occurrenceCount(1)
                .lastOccurredAt(now)
                .simulated(isSimulated)
                .build();

        savedAlert = alertRepository.save(alert);
        sseService.broadcast("COLD_CHAIN_ALERT", ColdChainAlertResponse.from(savedAlert));
        notifyWithDedup(batch, savedAlert, tempBreach, humBreach);

        log.warn("Cold-chain alert [{}] triggered for batch {}: {}", alertCategory, batch.getId(), message);
    }

    private void notifyWithDedup(MedicineBatch batch, ColdChainAlert alert, boolean tempBreach, boolean humBreach) {
        Notification.NotificationType type = (!tempBreach && humBreach)
                ? Notification.NotificationType.HUMIDITY_ALERT
                : Notification.NotificationType.COLD_CHAIN_ALERT;
        String sev = alert.getSeverity() != null ? alert.getSeverity().name() : "HIGH";
        String dedupKey = "COLD_CHAIN:" + batch.getId() + ":" + alert.getAlertCategory();

        notificationService.notifyWithDedup(
                "Cold-Chain " + alert.getAlertCategory().replace('_', ' ') + ": " + batch.getId(),
                alert.getMessage(),
                type,
                sev,
                "COLD_CHAIN",
                dedupKey,
                "/app/cold-chain",
                "BATCH",
                batch.getId(),
                null,
                batch.getCurrentOwner(),
                null
        );
    }

    private String determineCategory(boolean tempBreach, boolean humBreach, long recentBreachCount, ColdChainAlert.AlertSeverity severity) {
        if (severity == ColdChainAlert.AlertSeverity.CRITICAL) return "CRITICAL_EXCURSION";
        if (recentBreachCount >= 3) return "REPEATED_EXCURSION";
        if (tempBreach) return "TEMPERATURE_BREACH";
        if (humBreach) return "HUMIDITY_BREACH";
        return "TEMPERATURE_BREACH";
    }

    private String buildFallbackExcursionMessage(
            ColdChainReading reading,
            double minT,
            double maxT,
            double minH,
            double maxH,
            boolean tempBreach,
            boolean humBreach
    ) {
        if (tempBreach && humBreach) {
            return String.format("Temperature %.1f°C (safe %.1f–%.1f°C) and Humidity %.1f%% (safe %.0f–%.0f%%) breached permitted limits.",
                    reading.getTemperature(), minT, maxT, reading.getHumidity(), minH, maxH);
        }
        if (humBreach) {
            return String.format("Humidity %.1f%% exceeded permitted storage range (%.0f%% – %.0f%%).",
                    reading.getHumidity(), minH, maxH);
        }
        return String.format("Temperature %.1f°C exceeded safe range (%.1f°C – %.1f°C).",
                reading.getTemperature(), minT, maxT);
    }

    @Transactional(readOnly = true)
    public List<ColdChainReadingResponse> getReadings(String batchId) {
        return getReadings(batchId, null, null);
    }

    @Transactional(readOnly = true)
    public List<ColdChainReadingResponse> getReadings(String batchId, User currentUser) {
        return getReadings(batchId, null, currentUser);
    }

    @Transactional(readOnly = true)
    public List<ColdChainReadingResponse> getReadings(String batchId, Integer hours, User currentUser) {
        if (currentUser != null) {
            MedicineBatch batch = batchRepository.findById(batchId)
                    .orElseThrow(() -> new ResourceNotFoundException("MedicineBatch", "id", batchId));
            ensureBatchAccess(batch, currentUser);
        }
        List<ColdChainReading> list = (hours != null && hours > 0)
                ? readingRepository.findByBatchIdAndRecordedAtAfterOrderByRecordedAtAsc(
                        batchId, Instant.now().minus(Duration.ofHours(hours)))
                : readingRepository.findByBatchIdOrderByRecordedAtAsc(batchId);
        return list.stream().map(ColdChainReadingResponse::from).collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<ColdChainAlertResponse> getAlerts(String batchId) {
        return getAlerts(batchId, null);
    }

    @Transactional(readOnly = true)
    public List<ColdChainAlertResponse> getAlerts(String batchId, User currentUser) {
        if (currentUser != null) {
            MedicineBatch batch = batchRepository.findById(batchId)
                    .orElseThrow(() -> new ResourceNotFoundException("MedicineBatch", "id", batchId));
            ensureBatchAccess(batch, currentUser);
        }
        return alertRepository.findByBatchIdOrderByCreatedAtDesc(batchId).stream()
                .map(ColdChainAlertResponse::from)
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<ColdChainAlertResponse> getActiveAlerts() {
        return getActiveAlerts(null);
    }

    @Transactional(readOnly = true)
    public List<ColdChainAlertResponse> getActiveAlerts(User currentUser) {
        return alertRepository.findByIsResolvedFalseOrderByCreatedAtDesc().stream()
                .filter(alert -> isBatchAccessible(alert.getBatch(), currentUser))
                .map(ColdChainAlertResponse::from)
                .collect(Collectors.toList());
    }

    @Transactional
    public ColdChainAlertResponse updateAlertStatus(UUID alertId, String nextStatus, User currentUser) {
        ColdChainAlert alert = alertRepository.findById(alertId)
                .orElseThrow(() -> new ResourceNotFoundException("ColdChainAlert", "id", alertId.toString()));
        ensureBatchAccess(alert.getBatch(), currentUser);

        String normalized = nextStatus != null ? nextStatus.trim().toUpperCase() : "";
        if (!List.of("ACTIVE", "ACKNOWLEDGED", "RESOLVED").contains(normalized)) {
            throw new BadRequestException("Alert status must be ACTIVE, ACKNOWLEDGED, or RESOLVED.");
        }
        alert.setStatus(normalized);
        Instant now = Instant.now();
        if ("ACKNOWLEDGED".equals(normalized)) {
            alert.setAcknowledgedAt(now);
        } else if ("RESOLVED".equals(normalized)) {
            alert.setResolved(true);
            alert.setResolvedAt(now);
        } else {
            alert.setResolved(false);
        }
        ColdChainAlert saved = alertRepository.save(alert);
        ColdChainAlertResponse resp = ColdChainAlertResponse.from(saved);
        sseService.broadcast("COLD_CHAIN_ALERT_UPDATED", resp);
        return resp;
    }

    @Transactional
    public ColdChainSummaryResponse updateThresholds(String batchId, UpdateThresholdsRequest req, User currentUser) {
        MedicineBatch batch = batchRepository.findById(batchId)
                .orElseThrow(() -> new ResourceNotFoundException("MedicineBatch", "id", batchId));
        ensureBatchAccess(batch, currentUser);

        if (req.getMinTemp() >= req.getMaxTemp()) {
            throw new BadRequestException("Minimum temperature must be less than maximum temperature.");
        }
        if (req.getMinHumidity() >= req.getMaxHumidity()) {
            throw new BadRequestException("Minimum humidity must be less than maximum humidity.");
        }

        if (req.getMedicineCategory() != null && !req.getMedicineCategory().isBlank()) {
            batch.setMedicineCategory(req.getMedicineCategory().trim().toUpperCase());
        }
        batch.setMinPermittedTemp(req.getMinTemp());
        batch.setMaxPermittedTemp(req.getMaxTemp());
        batch.setMinPermittedHumidity(req.getMinHumidity());
        batch.setMaxPermittedHumidity(req.getMaxHumidity());
        batchRepository.save(batch);

        if (simulationRepository != null) {
            simulationRepository.findByBatchId(batchId).ifPresent(sim -> {
                sim.setMinTemp(req.getMinTemp());
                sim.setMaxTemp(req.getMaxTemp());
                sim.setMinHumidity(req.getMinHumidity());
                sim.setMaxHumidity(req.getMaxHumidity());
                sim.setUpdatedAt(Instant.now());
                simulationRepository.save(sim);
            });
        }

        return getBatchSummary(batchId, currentUser);
    }

    @Transactional(readOnly = true)
    public ColdChainSummaryResponse getBatchSummary(String batchId, User currentUser) {
        MedicineBatch batch = batchRepository.findById(batchId)
                .orElseThrow(() -> new ResourceNotFoundException("MedicineBatch", "id", batchId));
        ensureBatchAccess(batch, currentUser);

        double minT = batch.effectiveMinTemp();
        double maxT = batch.effectiveMaxTemp();
        double minH = batch.effectiveMinHumidity();
        double maxH = batch.effectiveMaxHumidity();

        List<ColdChainReading> readings = readingRepository.findByBatchIdOrderByRecordedAtAsc(batchId);
        List<ColdChainAlert> batchAlerts = alertRepository.findByBatchIdOrderByCreatedAtDesc(batchId);
        ColdChainReading latest = readings.isEmpty() ? null : readings.get(readings.size() - 1);

        long breachCount = readings.stream()
                .filter(r -> r.getTemperature() < minT || r.getTemperature() > maxT
                        || (r.getHumidity() != null && (r.getHumidity() < minH || r.getHumidity() > maxH)))
                .count();
        long activeAlertsCount = batchAlerts.stream().filter(a -> !a.isResolved()).count();

        ColdChainSimulation sim = simulationRepository != null
                ? simulationRepository.findByBatchId(batchId).orElse(null)
                : null;

        long excursionMinutes = sim != null && sim.getExcursionSeconds() > 0
                ? Math.max(1, Math.round(sim.getExcursionSeconds() / 60.0))
                : breachCount;

        Transfer activeTransfer = null;
        if (transferRepository != null) {
            List<Transfer> transfers = transferRepository.findAllByBatchOrderByInitiatedAtAsc(batch);
            activeTransfer = transfers.stream()
                    .filter(t -> t.getStatus() == TransferStatus.IN_TRANSIT || t.getStatus() == TransferStatus.INITIATED)
                    .reduce((first, second) -> second)
                    .orElse(transfers.isEmpty() ? null : transfers.get(transfers.size() - 1));
        }

        String overallStatus = "SAFE";
        if (sim != null && sim.getSensorHealthStatus() != null && readings.isEmpty()) {
            overallStatus = sim.getSensorHealthStatus();
        } else if (batchAlerts.stream().anyMatch(a -> !a.isResolved() && a.getSeverity() == ColdChainAlert.AlertSeverity.CRITICAL)
                || (latest != null && "CRITICAL".equals(latest.getSensorStatus()))) {
            overallStatus = "CRITICAL";
        } else if (activeAlertsCount > 0 || (latest != null && !"SAFE".equals(latest.getSensorStatus()))) {
            overallStatus = "WARNING";
        }

        String summaryMsg = readings.isEmpty()
                ? "No simulated telemetry recorded yet. Start the software IoT simulator or ingest readings to monitor conditions."
                : ("SAFE".equals(overallStatus)
                        ? String.format("All recent simulated sensor readings remain within %.1f–%.1f°C and %.0f–%.0f%% RH.", minT, maxT, minH, maxH)
                        : String.format("%d excursion reading(s) detected across %d total readings (%d active alert(s)).",
                                breachCount, readings.size(), activeAlertsCount));

        return ColdChainSummaryResponse.builder()
                .batchId(batch.getId())
                .medicineName(batch.getMedicineName())
                .medicineCategory(batch.effectiveMedicineCategory())
                .batchStatus(batch.getStatus().name())
                .currentOwner(batch.getCurrentOwner().getName())
                .shipmentNumber(activeTransfer != null ? activeTransfer.getShipmentNumber() : (latest != null ? latest.getShipmentNumber() : null))
                .shipmentStatus(activeTransfer != null ? activeTransfer.getStatus().name() : null)
                .shipmentRoute(activeTransfer != null ? activeTransfer.getFromOrg().getName() + " → " + activeTransfer.getToOrg().getName() : null)
                .currentLocation(latest != null ? latest.getLocation() : null)
                .overallStatus(overallStatus)
                .minTemp(minT)
                .maxTemp(maxT)
                .minHumidity(minH)
                .maxHumidity(maxH)
                .latestTemperature(latest != null ? Double.valueOf(latest.getTemperature()) : (sim != null ? sim.getLatestTemperature() : null))
                .latestHumidity(latest != null ? latest.getHumidity() : (sim != null ? sim.getLatestHumidity() : null))
                .sensorId(latest != null ? latest.getDeviceId() : (sim != null ? sim.getSensorId() : "SIM-IOT-01"))
                .lastUpdatedAt(latest != null ? latest.getRecordedAt() : (sim != null ? sim.getLastTickAt() : null))
                .totalReadings(readings.size())
                .breachReadings(breachCount)
                .activeAlertsCount(activeAlertsCount)
                .totalExcursionMinutes(excursionMinutes)
                .simulated(latest == null || latest.getSimulated() == null || latest.getSimulated())
                .conditionSummary(summaryMsg)
                .simulation(sim != null ? ColdChainSimulationResponse.from(sim) : null)
                .build();
    }

    public boolean isBatchAccessible(MedicineBatch batch, User currentUser) {
        if (currentUser == null || currentUser.getRole() == Role.ADMIN) {
            return true;
        }
        if (batch == null || currentUser.getOrganization() == null) {
            return false;
        }
        UUID orgId = currentUser.getOrganization().getId();
        boolean direct = (batch.getManufacturer() != null && batch.getManufacturer().getId().equals(orgId))
                || (batch.getCurrentOwner() != null && batch.getCurrentOwner().getId().equals(orgId));
        if (direct) return true;
        if (transferRepository != null) {
            return transferRepository.findAllByBatchOrderByInitiatedAtAsc(batch).stream()
                    .anyMatch(t -> t.getFromOrg().getId().equals(orgId) || t.getToOrg().getId().equals(orgId));
        }
        return false;
    }

    public void ensureBatchAccess(MedicineBatch batch, User currentUser) {
        if (!isBatchAccessible(batch, currentUser)) {
            throw new ForbiddenActionException("You are not authorized to access cold-chain telemetry for batch " + batch.getId());
        }
    }
}
