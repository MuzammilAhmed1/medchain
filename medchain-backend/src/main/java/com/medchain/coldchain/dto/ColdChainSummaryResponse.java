package com.medchain.coldchain.dto;

import lombok.Builder;
import lombok.Getter;

import java.time.Instant;

@Getter
@Builder
public class ColdChainSummaryResponse {
    private String batchId;
    private String medicineName;
    private String medicineCategory;
    private String batchStatus;
    private String currentOwner;
    private String shipmentNumber;
    private String shipmentStatus;
    private String shipmentRoute;
    private String currentLocation;
    private String overallStatus; // SAFE, WARNING, CRITICAL
    private double minTemp;
    private double maxTemp;
    private double minHumidity;
    private double maxHumidity;
    private Double latestTemperature;
    private Double latestHumidity;
    private String sensorId;
    private Instant lastUpdatedAt;
    private long totalReadings;
    private long breachReadings;
    private long activeAlertsCount;
    private long totalExcursionMinutes;
    private boolean simulated;
    private String conditionSummary;
    private ColdChainSimulationResponse simulation;
}
