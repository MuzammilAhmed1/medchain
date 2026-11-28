package com.medchain.coldchain.dto;

import com.medchain.coldchain.ColdChainSimulation;
import lombok.Builder;
import lombok.Getter;

import java.time.Instant;
import java.util.UUID;

@Getter
@Builder
public class ColdChainSimulationResponse {
    private UUID id;
    private String batchId;
    private String shipmentNumber;
    private String sensorId;
    private String status;
    private String conditionMode;
    private int intervalSeconds;
    private double minTemp;
    private double maxTemp;
    private double minHumidity;
    private double maxHumidity;
    private Double latestTemperature;
    private Double latestHumidity;
    private String sensorHealthStatus;
    private int tickCount;
    private long excursionSeconds;
    private int consecutiveBreachCount;
    private boolean simulated;
    private Instant lastTickAt;
    private Instant startedAt;
    private Instant updatedAt;

    public static ColdChainSimulationResponse from(ColdChainSimulation s) {
        return ColdChainSimulationResponse.builder()
                .id(s.getId())
                .batchId(s.getBatch().getId())
                .shipmentNumber(s.getShipmentNumber())
                .sensorId(s.getSensorId())
                .status(s.getStatus())
                .conditionMode(s.getConditionMode())
                .intervalSeconds(s.getIntervalSeconds())
                .minTemp(s.getMinTemp())
                .maxTemp(s.getMaxTemp())
                .minHumidity(s.getMinHumidity())
                .maxHumidity(s.getMaxHumidity())
                .latestTemperature(s.getLatestTemperature())
                .latestHumidity(s.getLatestHumidity())
                .sensorHealthStatus(s.getSensorHealthStatus())
                .tickCount(s.getTickCount())
                .excursionSeconds(s.getExcursionSeconds())
                .consecutiveBreachCount(s.getConsecutiveBreachCount())
                .simulated(true)
                .lastTickAt(s.getLastTickAt())
                .startedAt(s.getStartedAt())
                .updatedAt(s.getUpdatedAt())
                .build();
    }
}
