package com.medchain.recall.dto;

import jakarta.validation.constraints.Min;
import lombok.Getter;
import lombok.Setter;

import java.util.UUID;

@Getter
@Setter
public class UpdateRecoveryRequest {
    private UUID organizationId; // optional, only honored for ADMIN

    @Min(value = 0, message = "reportedAffectedUnits must be non-negative")
    private int reportedAffectedUnits;

    @Min(value = 0, message = "recoveredUnits must be non-negative")
    private int recoveredUnits;

    @Min(value = 0, message = "disposedUnits must be non-negative")
    private int disposedUnits;

    private String recoveryStatus; // ACKNOWLEDGED, RECOVERY_IN_PROGRESS, RECOVERED, DISPOSED
    private String recoveryNotes;
}
