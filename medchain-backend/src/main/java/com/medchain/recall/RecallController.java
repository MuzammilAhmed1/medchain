package com.medchain.recall;

import com.medchain.auth.User;
import com.medchain.recall.dto.InitiateRecallRequest;
import com.medchain.recall.dto.RecallResponse;
import com.medchain.recall.dto.UpdateRecoveryRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/recalls")
@RequiredArgsConstructor
public class RecallController {

    private final RecallService recallService;

    @GetMapping
    public ResponseEntity<List<RecallResponse>> list(
            @AuthenticationPrincipal User currentUser,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String severity,
            @RequestParam(required = false) String q
    ) {
        return ResponseEntity.ok(recallService.listRecalls(currentUser, status, severity, q));
    }

    @GetMapping("/{recallId}")
    public ResponseEntity<RecallResponse> detail(
            @PathVariable String recallId,
            @AuthenticationPrincipal User currentUser
    ) {
        return ResponseEntity.ok(recallService.getRecall(recallId, currentUser));
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('MANUFACTURER','ADMIN')")
    public ResponseEntity<RecallResponse> initiate(
            @Valid @RequestBody InitiateRecallRequest request,
            @AuthenticationPrincipal User currentUser
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(recallService.initiateRecall(request, currentUser));
    }

    @PostMapping("/{recallId}/acknowledge")
    public ResponseEntity<RecallResponse> acknowledge(
            @PathVariable String recallId,
            @AuthenticationPrincipal User currentUser
    ) {
        return ResponseEntity.ok(recallService.acknowledgeRecall(recallId, currentUser));
    }

    @PutMapping("/{recallId}/recovery")
    public ResponseEntity<RecallResponse> updateRecovery(
            @PathVariable String recallId,
            @Valid @RequestBody UpdateRecoveryRequest request,
            @AuthenticationPrincipal User currentUser
    ) {
        return ResponseEntity.ok(recallService.updateRecovery(recallId, request, currentUser));
    }

    @PostMapping("/{recallId}/close")
    @PreAuthorize("hasAnyRole('MANUFACTURER','ADMIN')")
    public ResponseEntity<RecallResponse> close(
            @PathVariable String recallId,
            @AuthenticationPrincipal User currentUser
    ) {
        return ResponseEntity.ok(recallService.closeRecall(recallId, currentUser));
    }
}
