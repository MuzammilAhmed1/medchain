package com.medchain.coldchain;

import com.medchain.auth.User;
import com.medchain.coldchain.dto.ColdChainAlertResponse;
import com.medchain.coldchain.dto.ColdChainReadingResponse;
import com.medchain.coldchain.dto.CreateReadingRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/cold-chain")
@RequiredArgsConstructor
public class ColdChainController {

    private final ColdChainService coldChainService;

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
            @AuthenticationPrincipal User currentUser
    ) {
        return ResponseEntity.ok(coldChainService.getReadings(batchId, currentUser));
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
}
