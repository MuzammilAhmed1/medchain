package com.medchain.prediction;

import com.medchain.auth.User;
import com.medchain.prediction.dto.DemandPredictionResponse;
import com.medchain.prediction.dto.ExpiryPredictionResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/predictions")
@RequiredArgsConstructor
public class PredictionController {

    private final PredictionService predictionService;

    @GetMapping("/demand")
    public ResponseEntity<List<DemandPredictionResponse>> getDemandPredictions(
            @AuthenticationPrincipal User currentUser,
            @RequestParam(required = false) String medicine,
            @RequestParam(required = false) UUID organizationId,
            @RequestParam(required = false, defaultValue = "30") int forecastDays
    ) {
        return ResponseEntity.ok(
                predictionService.forecastDemand(currentUser, medicine, organizationId, forecastDays)
        );
    }

    @GetMapping("/expiry/{batchId}")
    public ResponseEntity<ExpiryPredictionResponse> getBatchExpiryPrediction(
            @PathVariable String batchId,
            @AuthenticationPrincipal User currentUser
    ) {
        return ResponseEntity.ok(predictionService.predictBatchExpiry(batchId, currentUser));
    }

    @GetMapping("/expiry")
    public ResponseEntity<List<ExpiryPredictionResponse>> getHighExpiryRiskBatches(
            @AuthenticationPrincipal User currentUser
    ) {
        return ResponseEntity.ok(predictionService.getHighExpiryRiskBatches(currentUser));
    }
}
