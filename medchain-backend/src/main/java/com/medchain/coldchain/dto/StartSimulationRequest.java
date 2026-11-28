package com.medchain.coldchain.dto;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class StartSimulationRequest {
    private String conditionMode; // NORMAL, TEMP_BREACH, HUMIDITY_BREACH, CRITICAL
    private String sensorId;
    private String shipmentNumber;
    private Integer intervalSeconds;
    private Double minTemp;
    private Double maxTemp;
    private Double minHumidity;
    private Double maxHumidity;
}
