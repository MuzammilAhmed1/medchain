package com.medchain.prediction.dto;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.medchain.ai.dto.AiDemandResponse;
import com.medchain.prediction.DemandPredictionRecord;
import lombok.Builder;
import lombok.Getter;

import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

@Getter
@Builder
public class DemandPredictionResponse {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private UUID id;
    private String medicineName;
    private String organizationName;
    private int currentStock;
    private int predictedDemand7d;
    private int predictedDemand30d;
    private int predictedDemand90d;
    private int recommendedStock;
    private boolean shortageRisk;
    private boolean overstockRisk;
    private double confidence;
    private int sampleCount;
    private boolean hasSufficientData;
    private String modelType;
    private String explanation;
    private String trendDirection;
    private Double daysOfSupply;
    private int reorderQuantity;
    private int surplusQuantity;
    private int expiringSoonUnits;
    private String dataUsedSummary;
    private boolean estimated;
    private List<AiDemandResponse.RecommendationDto> recommendations;
    private List<AiDemandResponse.SeriesPointDto> series;
    private Instant createdAt;

    public static DemandPredictionResponse from(DemandPredictionRecord r) {
        List<AiDemandResponse.RecommendationDto> recs = Collections.emptyList();
        List<AiDemandResponse.SeriesPointDto> pts = Collections.emptyList();
        try {
            if (r.getRecommendationsJson() != null && !r.getRecommendationsJson().isBlank()) {
                recs = MAPPER.readValue(r.getRecommendationsJson(), new TypeReference<>() {});
            }
        } catch (Exception ignored) {}
        try {
            if (r.getSeriesJson() != null && !r.getSeriesJson().isBlank()) {
                pts = MAPPER.readValue(r.getSeriesJson(), new TypeReference<>() {});
            }
        } catch (Exception ignored) {}

        return DemandPredictionResponse.builder()
                .id(r.getId())
                .medicineName(r.getMedicineName())
                .organizationName(r.getOrganizationName())
                .currentStock(r.getCurrentStock())
                .predictedDemand7d(r.getPredictedDemand7d())
                .predictedDemand30d(r.getPredictedDemand30d())
                .predictedDemand90d(r.getPredictedDemand90d())
                .recommendedStock(r.getRecommendedStock())
                .shortageRisk(r.isShortageRisk())
                .overstockRisk(r.isOverstockRisk())
                .confidence(r.getConfidence())
                .sampleCount(r.getSampleCount())
                .hasSufficientData(r.isHasSufficientData())
                .modelType(r.getModelType())
                .explanation(r.getExplanation())
                .trendDirection(r.getTrendDirection() != null ? r.getTrendDirection() : "STABLE")
                .daysOfSupply(r.getDaysOfSupply())
                .reorderQuantity(r.getReorderQuantity() != null ? r.getReorderQuantity() : 0)
                .surplusQuantity(r.getSurplusQuantity() != null ? r.getSurplusQuantity() : 0)
                .expiringSoonUnits(r.getExpiringSoonUnits() != null ? r.getExpiringSoonUnits() : 0)
                .dataUsedSummary(r.getDataUsedSummary())
                .estimated(r.getEstimated() == null || r.getEstimated())
                .recommendations(recs)
                .series(pts)
                .createdAt(r.getCreatedAt())
                .build();
    }
}
