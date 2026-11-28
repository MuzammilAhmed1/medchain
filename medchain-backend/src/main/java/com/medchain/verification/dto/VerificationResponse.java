package com.medchain.verification.dto;

import com.medchain.batch.dto.BatchDetailResponse;
import com.medchain.recall.dto.RecallSummaryDto;

public record VerificationResponse(
        boolean found,
        boolean authentic,
        BatchDetailResponse batch,
        RecallSummaryDto recall
) {
    public VerificationResponse(boolean found, boolean authentic, BatchDetailResponse batch) {
        this(found, authentic, batch, null);
    }

    public static VerificationResponse notFound() {
        return new VerificationResponse(false, false, null, null);
    }
}
