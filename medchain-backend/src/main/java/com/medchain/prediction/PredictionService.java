package com.medchain.prediction;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.medchain.ai.AiRiskClient;
import com.medchain.ai.dto.*;
import com.medchain.auth.Role;
import com.medchain.auth.User;
import com.medchain.batch.BatchRepository;
import com.medchain.batch.BatchStatus;
import com.medchain.batch.MedicineBatch;
import com.medchain.batch.RiskLevel;
import com.medchain.common.exception.ForbiddenActionException;
import com.medchain.common.exception.ResourceNotFoundException;
import com.medchain.notification.Notification;
import com.medchain.notification.NotificationService;
import com.medchain.org.Organization;
import com.medchain.org.OrganizationRepository;
import com.medchain.prediction.dto.DemandPredictionResponse;
import com.medchain.prediction.dto.ExpiryPredictionResponse;
import com.medchain.transfer.Transfer;
import com.medchain.transfer.TransferRepository;
import com.medchain.transfer.TransferStatus;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class PredictionService {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final BatchRepository batchRepository;
    private final TransferRepository transferRepository;
    private final OrganizationRepository organizationRepository;
    private final DemandPredictionRepository demandPredictionRepository;
    private final ExpiryPredictionRepository expiryPredictionRepository;
    private final AiRiskClient aiRiskClient;
    private final NotificationService notificationService;

    @Transactional
    public List<DemandPredictionResponse> forecastDemandForAllMedicines() {
        return forecastDemand(null, null, null, 30);
    }

    @Transactional
    public List<DemandPredictionResponse> forecastDemand(
            User currentUser,
            String medicineFilter,
            UUID organizationId,
            int forecastDays
    ) {
        int clampedDays = Math.max(7, Math.min(90, forecastDays));
        Organization targetOrg = null;

        if (currentUser != null && currentUser.getRole() != Role.ADMIN) {
            if (currentUser.getOrganization() == null) {
                throw new ForbiddenActionException("User organization required for demand forecasting.");
            }
            if (organizationId != null && !organizationId.equals(currentUser.getOrganization().getId())) {
                throw new ForbiddenActionException("You are not authorized to access forecasts for another organization.");
            }
            targetOrg = currentUser.getOrganization();
        } else if (organizationId != null && organizationRepository != null) {
            targetOrg = organizationRepository.findById(organizationId)
                    .orElseThrow(() -> new ResourceNotFoundException("Organization", "id", organizationId.toString()));
        }

        List<MedicineBatch> scopedBatches;
        if (targetOrg != null) {
            Map<String, MedicineBatch> visible = new LinkedHashMap<>();
            for (MedicineBatch b : batchRepository.findAllByManufacturerOrCurrentOwnerOrderByCreatedAtDesc(targetOrg, targetOrg)) {
                visible.put(b.getId(), b);
            }
            for (Transfer t : transferRepository.findAllByFromOrgOrToOrgOrderByInitiatedAtDesc(targetOrg, targetOrg)) {
                if (t.getBatch() != null) {
                    visible.putIfAbsent(t.getBatch().getId(), t.getBatch());
                }
            }
            scopedBatches = new ArrayList<>(visible.values());
        } else {
            scopedBatches = batchRepository.findAll();
        }

        String medNeedle = (medicineFilter != null && !medicineFilter.isBlank()) ? medicineFilter.trim().toLowerCase() : null;
        Set<String> medicineNames = scopedBatches.stream()
                .map(MedicineBatch::getMedicineName)
                .filter(name -> medNeedle == null || name.toLowerCase().contains(medNeedle))
                .collect(Collectors.toCollection(LinkedHashSet::new));

        LocalDate horizonCutoff = LocalDate.now(ZoneOffset.UTC).plusDays(60);
        List<DemandPredictionResponse> responses = new ArrayList<>();

        for (String medName : medicineNames) {
            List<MedicineBatch> medBatches = scopedBatches.stream()
                    .filter(b -> b.getMedicineName().equalsIgnoreCase(medName))
                    .collect(Collectors.toList());

            Organization finalTargetOrg = targetOrg;
            int currentStock = medBatches.stream()
                    .filter(b -> b.getStatus() != BatchStatus.RECALLED)
                    .filter(b -> finalTargetOrg == null || (b.getCurrentOwner() != null && b.getCurrentOwner().getId().equals(finalTargetOrg.getId())))
                    .mapToInt(MedicineBatch::getQuantity)
                    .sum();

            int expiringSoonUnits = medBatches.stream()
                    .filter(b -> b.getStatus() != BatchStatus.RECALLED)
                    .filter(b -> finalTargetOrg == null || (b.getCurrentOwner() != null && b.getCurrentOwner().getId().equals(finalTargetOrg.getId())))
                    .filter(b -> b.getExpiryDate() != null && !b.getExpiryDate().isAfter(horizonCutoff))
                    .mapToInt(MedicineBatch::getQuantity)
                    .sum();

            List<AiDemandRequest.HistoricalDemandPointDto> history = new ArrayList<>();
            for (MedicineBatch b : medBatches) {
                history.add(AiDemandRequest.HistoricalDemandPointDto.builder()
                        .timestamp(b.getCreatedAt())
                        .quantity(b.getQuantity())
                        .build());

                List<Transfer> transfers = transferRepository.findAllByBatchOrderByInitiatedAtAsc(b);
                for (Transfer t : transfers) {
                    if (t.getStatus() == TransferStatus.RECEIVED || t.getStatus() == TransferStatus.IN_TRANSIT) {
                        history.add(AiDemandRequest.HistoricalDemandPointDto.builder()
                                .timestamp(t.getReceivedAt() != null ? t.getReceivedAt() : t.getInitiatedAt())
                                .quantity(b.getQuantity())
                                .build());
                    }
                }
            }

            AiDemandRequest req = AiDemandRequest.builder()
                    .medicineName(medName)
                    .currentStock(currentStock)
                    .forecastDays(clampedDays)
                    .expiringSoonUnits(expiringSoonUnits)
                    .organizationName(targetOrg != null ? targetOrg.getName() : "All Network")
                    .history(history)
                    .build();

            Optional<AiDemandResponse> aiResOpt = aiRiskClient.predictDemand(req);
            DemandPredictionRecord record;

            if (aiResOpt.isPresent()) {
                AiDemandResponse aiRes = aiResOpt.get();
                record = DemandPredictionRecord.builder()
                        .medicineName(medName)
                        .organization(targetOrg)
                        .organizationName(targetOrg != null ? targetOrg.getName() : "All Network")
                        .currentStock(currentStock)
                        .predictedDemand7d(aiRes.getPredictedDemand7d())
                        .predictedDemand30d(aiRes.getPredictedDemand30d())
                        .predictedDemand90d(aiRes.getPredictedDemand90d())
                        .recommendedStock(aiRes.getRecommendedStock())
                        .shortageRisk(aiRes.isShortageRisk())
                        .overstockRisk(aiRes.isOverstockRisk())
                        .confidence(aiRes.getConfidence())
                        .sampleCount(aiRes.getSampleCount())
                        .hasSufficientData(aiRes.isHasSufficientData())
                        .modelType(aiRes.getModelType())
                        .explanation(aiRes.getExplanation())
                        .trendDirection(aiRes.getTrendDirection())
                        .daysOfSupply(aiRes.getDaysOfSupply())
                        .reorderQuantity(aiRes.getReorderQuantity())
                        .surplusQuantity(aiRes.getSurplusQuantity())
                        .expiringSoonUnits(expiringSoonUnits)
                        .dataUsedSummary(aiRes.getDataUsedSummary())
                        .estimated(aiRes.getIsEstimated() == null || aiRes.getIsEstimated())
                        .recommendationsJson(toJson(aiRes.getRecommendations()))
                        .seriesJson(toJson(aiRes.getSeries()))
                        .build();

                Organization notifyOrg = targetOrg != null ? targetOrg : (!medBatches.isEmpty() ? medBatches.get(0).getCurrentOwner() : null);
                if (aiRes.isShortageRisk()) {
                    notificationService.notifyWithDedup(
                            "Medicine Shortage Risk: " + medName,
                            String.format("Current inventory (%d) is below predicted 30-day demand (%d units).",
                                    currentStock, aiRes.getPredictedDemand30d()),
                            Notification.NotificationType.PREDICTED_SHORTAGE,
                            "HIGH",
                            "AI_RISK",
                            "SHORTAGE:" + medName.toUpperCase() + ":" + (notifyOrg != null ? notifyOrg.getId() : "GLOBAL"),
                            "/app/forecasts",
                            "MEDICINE",
                            medName,
                            null,
                            notifyOrg,
                            null
                    );
                } else if (aiRes.isOverstockRisk()) {
                    notificationService.notifyWithDedup(
                            "Overstock Alert: " + medName,
                            String.format("Inventory (%d units) exceeds 90-day projected demand (%d units). Consider surplus redistribution.",
                                    currentStock, aiRes.getPredictedDemand90d()),
                            Notification.NotificationType.OVERSTOCK_WARNING,
                            "MEDIUM",
                            "AI_RISK",
                            "OVERSTOCK:" + medName.toUpperCase() + ":" + (notifyOrg != null ? notifyOrg.getId() : "GLOBAL"),
                            "/app/forecasts",
                            "MEDICINE",
                            medName,
                            null,
                            notifyOrg,
                            null
                    );
                }
            } else {
                List<AiDemandResponse.RecommendationDto> fallbackRecs = new ArrayList<>();
                if (expiringSoonUnits > 0) {
                    fallbackRecs.add(AiDemandResponse.RecommendationDto.builder()
                            .actionType("PRIORITIZE_EXPIRING")
                            .priority("HIGH")
                            .title("Prioritize " + expiringSoonUnits + " unit(s) nearing expiry")
                            .rationale("Batches expire within 60 days; dispatch via FEFO.")
                            .suggestedUnits(expiringSoonUnits)
                            .build());
                }
                record = DemandPredictionRecord.builder()
                        .medicineName(medName)
                        .organization(targetOrg)
                        .organizationName(targetOrg != null ? targetOrg.getName() : "All Network")
                        .currentStock(currentStock)
                        .predictedDemand7d(0)
                        .predictedDemand30d(0)
                        .predictedDemand90d(0)
                        .recommendedStock(currentStock)
                        .shortageRisk(false)
                        .overstockRisk(false)
                        .confidence(0.0)
                        .sampleCount(history.size())
                        .hasSufficientData(false)
                        .modelType("linear-trend-v1.0")
                        .explanation("AI service unavailable; showing live inventory and expiry metrics.")
                        .trendDirection("INSUFFICIENT_DATA")
                        .expiringSoonUnits(expiringSoonUnits)
                        .dataUsedSummary("Observed " + history.size() + " supply-chain records (AI engine offline).")
                        .estimated(true)
                        .recommendationsJson(toJson(fallbackRecs))
                        .build();
            }

            DemandPredictionRecord saved = demandPredictionRepository.save(record);
            responses.add(DemandPredictionResponse.from(saved));
        }

        return responses;
    }

    @Transactional
    public ExpiryPredictionResponse predictBatchExpiry(String batchId) {
        return predictBatchExpiry(batchId, null);
    }

    @Transactional
    public ExpiryPredictionResponse predictBatchExpiry(String batchId, User currentUser) {
        MedicineBatch batch = batchRepository.findById(batchId)
                .orElseThrow(() -> new ResourceNotFoundException("MedicineBatch", "id", batchId));
        if (!isBatchAccessible(batch, currentUser)) {
            throw new ForbiddenActionException("You are not authorized to access expiry forecasts for batch " + batchId);
        }

        List<Transfer> transfers = transferRepository.findAllByBatchOrderByInitiatedAtAsc(batch);
        int totalUnitsMoved = (int) transfers.stream()
                .filter(t -> t.getStatus() == TransferStatus.RECEIVED)
                .count() * batch.getQuantity();

        long daysInCirculation = Math.max(1, Duration.between(batch.getCreatedAt(), Instant.now()).toDays());

        Instant expiryInstant = batch.getExpiryDate().atStartOfDay().toInstant(ZoneOffset.UTC);
        Instant mfgInstant = batch.getManufacturingDate().atStartOfDay().toInstant(ZoneOffset.UTC);

        AiExpiryRequest req = AiExpiryRequest.builder()
                .batchId(batch.getId())
                .currentQuantity(batch.getQuantity())
                .manufacturingDate(mfgInstant)
                .expiryDate(expiryInstant)
                .totalUnitsMoved(totalUnitsMoved)
                .daysInCirculation((int) daysInCirculation)
                .build();

        Optional<AiExpiryResponse> aiResOpt = aiRiskClient.predictExpiry(req);

        ExpiryPredictionRecord record;
        if (aiResOpt.isPresent()) {
            AiExpiryResponse aiRes = aiResOpt.get();
            RiskLevel rl = RiskLevel.LOW;
            try {
                rl = RiskLevel.valueOf(aiRes.getRiskLevel());
            } catch (Exception ignored) {}

            record = ExpiryPredictionRecord.builder()
                    .batch(batch)
                    .currentQuantity(batch.getQuantity())
                    .daysToExpiry(aiRes.getDaysToExpiry())
                    .predictedMovement(aiRes.getPredictedMovementBeforeExpiry())
                    .estimatedRemaining(aiRes.getEstimatedRemainingQuantity())
                    .remainingPercentage(aiRes.getRemainingPercentage())
                    .riskLevel(rl)
                    .dailyBurnRate(aiRes.getDailyBurnRate())
                    .explanation(aiRes.getExplanation())
                    .hasSufficientData(aiRes.isHasSufficientData())
                    .build();

            if (rl == RiskLevel.HIGH) {
                notificationService.notifyWithDedup(
                        "Expiry Risk Alert: " + batch.getId(),
                        aiRes.getExplanation(),
                        Notification.NotificationType.EXPIRY_WARNING,
                        "HIGH",
                        "EXPIRY",
                        "EXPIRY_PRED:" + batch.getId() + ":" + batch.getCurrentOwner().getId(),
                        "/app/forecasts",
                        "BATCH",
                        batch.getId(),
                        null,
                        batch.getCurrentOwner(),
                        null
                );
            }
        } else {
            long daysToExpiry = Math.max(0, Duration.between(Instant.now(), expiryInstant).toDays());
            record = ExpiryPredictionRecord.builder()
                    .batch(batch)
                    .currentQuantity(batch.getQuantity())
                    .daysToExpiry((int) daysToExpiry)
                    .predictedMovement(0)
                    .estimatedRemaining(batch.getQuantity())
                    .remainingPercentage(100.0)
                    .riskLevel(daysToExpiry <= 60 ? RiskLevel.HIGH : RiskLevel.LOW)
                    .dailyBurnRate(0.0)
                    .explanation("Calculated from calendar shelf-life remaining (AI service unavailable).")
                    .hasSufficientData(false)
                    .build();
        }

        ExpiryPredictionRecord saved = expiryPredictionRepository.save(record);
        return ExpiryPredictionResponse.from(saved);
    }

    @Transactional(readOnly = true)
    public List<DemandPredictionResponse> getLatestDemandPredictions() {
        return demandPredictionRepository.findAll().stream()
                .map(DemandPredictionResponse::from)
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<ExpiryPredictionResponse> getHighExpiryRiskBatches() {
        return getHighExpiryRiskBatches(null);
    }

    @Transactional(readOnly = true)
    public List<ExpiryPredictionResponse> getHighExpiryRiskBatches(User currentUser) {
        return expiryPredictionRepository.findByRiskLevelInOrderByCreatedAtDesc(List.of(RiskLevel.HIGH)).stream()
                .filter(rec -> isBatchAccessible(rec.getBatch(), currentUser))
                .map(ExpiryPredictionResponse::from)
                .collect(Collectors.toList());
    }

    private boolean isBatchAccessible(MedicineBatch batch, User currentUser) {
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
        return transferRepository.findAllByBatchOrderByInitiatedAtAsc(batch).stream()
                .anyMatch(t -> t.getFromOrg().getId().equals(orgId) || t.getToOrg().getId().equals(orgId));
    }

    private String toJson(Object value) {
        if (value == null) return null;
        try {
            return MAPPER.writeValueAsString(value);
        } catch (Exception e) {
            return null;
        }
    }
}
