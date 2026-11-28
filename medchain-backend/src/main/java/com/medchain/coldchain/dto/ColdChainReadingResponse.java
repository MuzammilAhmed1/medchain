package com.medchain.coldchain.dto;

import com.medchain.coldchain.ColdChainReading;
import lombok.Builder;
import lombok.Getter;

import java.time.Instant;
import java.util.UUID;

@Getter
@Builder
public class ColdChainReadingResponse {
    private UUID id;
    private String batchId;
    private String deviceId;
    private double temperature;
    private Double humidity;
    private String location;
    private String shipmentNumber;
    private String sensorStatus;
    private boolean simulated;
    private Double minTemp;
    private Double maxTemp;
    private Double minHumidity;
    private Double maxHumidity;
    private Instant recordedAt;
    private Instant createdAt;

    public static ColdChainReadingResponse from(ColdChainReading r) {
        return ColdChainReadingResponse.builder()
                .id(r.getId())
                .batchId(r.getBatch().getId())
                .deviceId(r.getDeviceId())
                .temperature(r.getTemperature())
                .humidity(r.getHumidity())
                .location(r.getLocation())
                .shipmentNumber(r.getShipmentNumber())
                .sensorStatus(r.getSensorStatus() != null ? r.getSensorStatus() : "SAFE")
                .simulated(r.getSimulated() == null || r.getSimulated())
                .minTemp(r.getMinTempSnapshot())
                .maxTemp(r.getMaxTempSnapshot())
                .minHumidity(r.getMinHumiditySnapshot())
                .maxHumidity(r.getMaxHumiditySnapshot())
                .recordedAt(r.getRecordedAt())
                .createdAt(r.getCreatedAt())
                .build();
    }
}
