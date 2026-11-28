package com.medchain.ai.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.List;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AiDemandResponse {
    private String medicineName;
    private int currentStock;
    private int predictedDemand7d;
    private int predictedDemand30d;
    private int predictedDemand90d;
    private int recommendedStock;
    private boolean shortageRisk;
    private boolean overstockRisk;
    private double confidence;
    private String modelType;
    private int sampleCount;
    private boolean hasSufficientData;
    private String explanation;
    private String trendDirection;
    private Double daysOfSupply;
    private Integer reorderQuantity;
    private Integer surplusQuantity;
    private String dataUsedSummary;
    private Boolean isEstimated;
    private List<RecommendationDto> recommendations;
    private List<SeriesPointDto> series;

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class RecommendationDto {
        private String actionType;
        private String priority;
        private String title;
        private String rationale;
        private int suggestedUnits;
    }

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class SeriesPointDto {
        private String label;
        private Integer actualDemand;
        private int predictedDemand;
    }
}
