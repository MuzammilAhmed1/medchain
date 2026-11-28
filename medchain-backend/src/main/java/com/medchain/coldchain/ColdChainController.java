package com.medchain.coldchain;

import com.medchain.auth.User;
import com.medchain.coldchain.dto.*;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/cold-chain")
@RequiredArgsConstructor
public class ColdChainController {

    private final ColdChainService coldChainService;
    private final ColdChainSimulatorService simulatorService;

    @PostMapping("/readings")
    public ResponseEntity<ColdChainReadingResponse> ingestReading(
            @Valid @RequestBody CreateReadingRequest request,
            @AuthenticationPrincipal User currentUser
    ) {
        ColdChainReadingResponse response = coldChainService.recordReading(request, currentUser);
        return ResponseEntity.status(HttpStatus.CREATED).body(response);
    }

    @GetMapping("/batches/{batchId}")
    public ResponseEntity<List<ColdChainReadingResponse>> getBatchReadings(
            @PathVariable String batchId,
            @RequestParam(required = false) Integer hours,
            @AuthenticationPrincipal User currentUser
    ) {
        return ResponseEntity.ok(coldChainService.getReadings(batchId, hours, currentUser));
    }

    @GetMapping("/batches/{batchId}/summary")
    public ResponseEntity<ColdChainSummaryResponse> getBatchSummary(
            @PathVariable String batchId,
            @AuthenticationPrincipal User currentUser
    ) {
        return ResponseEntity.ok(coldChainService.getBatchSummary(batchId, currentUser));
    }

    @PutMapping("/batches/{batchId}/thresholds")
    public ResponseEntity<ColdChainSummaryResponse> updateThresholds(
            @PathVariable String batchId,
            @Valid @RequestBody UpdateThresholdsRequest request,
            @AuthenticationPrincipal User currentUser
    ) {
        return ResponseEntity.ok(coldChainService.updateThresholds(batchId, request, currentUser));
    }

    @GetMapping("/batches/{batchId}/alerts")
    public ResponseEntity<List<ColdChainAlertResponse>> getBatchAlerts(
            @PathVariable String batchId,
            @AuthenticationPrincipal User currentUser
    ) {
        return ResponseEntity.ok(coldChainService.getAlerts(batchId, currentUser));
    }

    @GetMapping("/alerts/active")
    public ResponseEntity<List<ColdChainAlertResponse>> getActiveAlerts(
            @AuthenticationPrincipal User currentUser
    ) {
        return ResponseEntity.ok(coldChainService.getActiveAlerts(currentUser));
    }

    @PatchMapping("/alerts/{alertId}/status")
    public ResponseEntity<ColdChainAlertResponse> updateAlertStatus(
            @PathVariable UUID alertId,
            @RequestBody Map<String, String> body,
            @AuthenticationPrincipal User currentUser
    ) {
        return ResponseEntity.ok(coldChainService.updateAlertStatus(alertId, body.get("status"), currentUser));
    }

    @GetMapping("/simulations")
    public ResponseEntity<List<ColdChainSimulationResponse>> listSimulations(
            @AuthenticationPrincipal User currentUser
    ) {
        return ResponseEntity.ok(simulatorService.listSimulations(currentUser));
    }

    @GetMapping("/simulations/{batchId}")
    public ResponseEntity<ColdChainSimulationResponse> getSimulation(
            @PathVariable String batchId,
            @AuthenticationPrincipal User currentUser
    ) {
        return ResponseEntity.ok(simulatorService.getSimulation(batchId, currentUser));
    }

    @PostMapping("/simulations/{batchId}/start")
    public ResponseEntity<ColdChainSimulationResponse> startSimulation(
            @PathVariable String batchId,
            @RequestBody(required = false) StartSimulationRequest request,
            @AuthenticationPrincipal User currentUser
    ) {
        return ResponseEntity.ok(simulatorService.startSimulation(batchId, request, currentUser));
    }

    @PostMapping("/simulations/{batchId}/pause")
    public ResponseEntity<ColdChainSimulationResponse> pauseSimulation(
            @PathVariable String batchId,
            @AuthenticationPrincipal User currentUser
    ) {
        return ResponseEntity.ok(simulatorService.pauseSimulation(batchId, currentUser));
    }

    @PostMapping("/simulations/{batchId}/resume")
    public ResponseEntity<ColdChainSimulationResponse> resumeSimulation(
            @PathVariable String batchId,
            @AuthenticationPrincipal User currentUser
    ) {
        return ResponseEntity.ok(simulatorService.resumeSimulation(batchId, currentUser));
    }

    @PostMapping("/simulations/{batchId}/stop")
    public ResponseEntity<ColdChainSimulationResponse> stopSimulation(
            @PathVariable String batchId,
            @AuthenticationPrincipal User currentUser
    ) {
        return ResponseEntity.ok(simulatorService.stopSimulation(batchId, currentUser));
    }

    @PostMapping("/simulations/{batchId}/mode")
    public ResponseEntity<ColdChainSimulationResponse> changeMode(
            @PathVariable String batchId,
            @RequestBody Map<String, String> body,
            @AuthenticationPrincipal User currentUser
    ) {
        return ResponseEntity.ok(simulatorService.changeConditionMode(batchId, body.get("conditionMode"), currentUser));
    }

    @PostMapping("/simulations/{batchId}/reset")
    public ResponseEntity<ColdChainSimulationResponse> resetSimulation(
            @PathVariable String batchId,
            @AuthenticationPrincipal User currentUser
    ) {
        return ResponseEntity.ok(simulatorService.resetSimulation(batchId, currentUser));
    }
}
