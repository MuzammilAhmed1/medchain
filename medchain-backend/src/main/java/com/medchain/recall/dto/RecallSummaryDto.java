package com.medchain.recall.dto;

import com.medchain.recall.RecallCase;
import lombok.Builder;
import lombok.Getter;

import java.time.Instant;

@Getter
@Builder
public class RecallSummaryDto {
    private String recallId;
    private String reason;
    private String severity;
    private String status;
    private String requiredAction;
    private String initiatingOrg;
    private Instant recallDate;
    private String blockchainStatus;

    public static RecallSummaryDto from(RecallCase r) {
        return RecallSummaryDto.builder()
                .recallId(r.getId())
                .reason(r.getReason())
                .severity(r.getSeverity())
                .status(r.getStatus())
                .requiredAction(r.getRequiredAction())
                .initiatingOrg(r.getInitiatingOrg().getName())
                .recallDate(r.getCreatedAt())
                .blockchainStatus(r.getBlockchainStatus())
                .build();
    }
}
