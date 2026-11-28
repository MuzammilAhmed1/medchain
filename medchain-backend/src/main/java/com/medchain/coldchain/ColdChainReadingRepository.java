package com.medchain.coldchain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Repository
public interface ColdChainReadingRepository extends JpaRepository<ColdChainReading, UUID> {
    List<ColdChainReading> findByBatchIdOrderByRecordedAtAsc(String batchId);
    List<ColdChainReading> findByBatchIdAndRecordedAtAfterOrderByRecordedAtAsc(String batchId, Instant after);
    List<ColdChainReading> findTop100ByBatchIdOrderByRecordedAtDesc(String batchId);
    List<ColdChainReading> findByShipmentNumberOrderByRecordedAtAsc(String shipmentNumber);
}
