package com.medchain.recall.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class InitiateRecallRequest {
    @NotBlank(message = "Batch ID is required")
    private String batchId;

    @NotBlank(message = "Recall reason is required")
    private String reason;

    private String severity; // LOW, MEDIUM, HIGH, CRITICAL
    private String description;
    private String requiredAction;
}
