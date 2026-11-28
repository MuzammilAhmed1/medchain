package com.medchain.coldchain.dto;

import com.medchain.coldchain.ColdChainAlert;
import lombok.Builder;
import lombok.Getter;

import java.time.Instant;
import java.util.UUID;

@Getter
@Builder
public class ColdChainAlertResponse {
    private UUID id;
    private String batchId;
    private String severity;
    private String alertCategory;
    private String status;
    private String message;
    private double recordedTemperature;
    private Double recordedHumidity;
    private double minPermitted;
    private double maxPermitted;
    private Double minHumidity;
    private Double maxHumidity;
    private int durationMinutes;
    private double degreeMinutesExcursion;
    private int occurrenceCount;
    private boolean simulated;
    private boolean isResolved;
    private Instant lastOccurredAt;
    private Instant createdAt;

    public static ColdChainAlertResponse from(ColdChainAlert a) {
        String effectiveStatus = a.getStatus() != null
                ? a.getStatus()
                : (a.isResolved() ? "RESOLVED" : "ACTIVE");
        return ColdChainAlertResponse.builder()
                .id(a.getId())
                .batchId(a.getBatch().getId())
                .severity(a.getSeverity().name())
                .alertCategory(a.getAlertCategory() != null ? a.getAlertCategory() : "TEMPERATURE_BREACH")
                .status(effectiveStatus)
                .message(a.getMessage())
                .recordedTemperature(a.getRecordedTemperature())
                .recordedHumidity(a.getRecordedHumidity())
                .minPermitted(a.getMinPermitted())
                .maxPermitted(a.getMaxPermitted())
                .minHumidity(a.getMinHumidity())
                .maxHumidity(a.getMaxHumidity())
                .durationMinutes(a.getDurationMinutes())
                .degreeMinutesExcursion(a.getDegreeMinutesExcursion())
                .occurrenceCount(a.getOccurrenceCount() != null ? a.getOccurrenceCount() : 1)
                .simulated(a.getSimulated() == null || a.getSimulated())
                .isResolved(a.isResolved())
                .lastOccurredAt(a.getLastOccurredAt() != null ? a.getLastOccurredAt() : a.getCreatedAt())
                .createdAt(a.getCreatedAt())
                .build();
    }
}
