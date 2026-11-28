package com.medchain.coldchain;

import com.medchain.batch.MedicineBatch;
import com.medchain.org.Organization;
import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "cold_chain_simulations", indexes = {
        @Index(name = "idx_cc_sim_batch", columnList = "batch_id", unique = true),
        @Index(name = "idx_cc_sim_status", columnList = "status")
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ColdChainSimulation {

    @Id
    @GeneratedValue
    private UUID id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "batch_id", nullable = false, unique = true)
    private MedicineBatch batch;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "organization_id")
    private Organization organization;

    @Column(name = "shipment_number")
    private String shipmentNumber;

    @Column(name = "sensor_id", nullable = false)
    @Builder.Default
    private String sensorId = "SIM-IOT-01";

    @Column(nullable = false)
    @Builder.Default
    private String status = "STOPPED"; // RUNNING, PAUSED, STOPPED

    @Column(name = "condition_mode", nullable = false)
    @Builder.Default
    private String conditionMode = "NORMAL"; // NORMAL, TEMP_BREACH, HUMIDITY_BREACH, CRITICAL

    @Column(name = "interval_seconds", nullable = false)
    @Builder.Default
    private int intervalSeconds = 8;

    @Column(name = "min_temp", nullable = false)
    @Builder.Default
    private double minTemp = 2.0;

    @Column(name = "max_temp", nullable = false)
    @Builder.Default
    private double maxTemp = 8.0;

    @Column(name = "min_humidity", nullable = false)
    @Builder.Default
    private double minHumidity = 30.0;

    @Column(name = "max_humidity", nullable = false)
    @Builder.Default
    private double maxHumidity = 65.0;

    @Column(name = "latest_temperature")
    private Double latestTemperature;

    @Column(name = "latest_humidity")
    private Double latestHumidity;

    @Column(name = "sensor_health_status")
    @Builder.Default
    private String sensorHealthStatus = "SAFE"; // SAFE, WARNING, CRITICAL

    @Column(name = "tick_count", nullable = false)
    @Builder.Default
    private int tickCount = 0;

    @Column(name = "excursion_seconds", nullable = false)
    @Builder.Default
    private long excursionSeconds = 0;

    @Column(name = "consecutive_breach_count", nullable = false)
    @Builder.Default
    private int consecutiveBreachCount = 0;

    @Column(name = "last_tick_at")
    private Instant lastTickAt;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "updated_at", nullable = false)
    @Builder.Default
    private Instant updatedAt = Instant.now();
}
