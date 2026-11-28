package com.medchain.recall;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface RecallCaseRepository extends JpaRepository<RecallCase, String> {
    List<RecallCase> findAllByOrderByCreatedAtDesc();
    Optional<RecallCase> findFirstByBatchIdOrderByCreatedAtDesc(String batchId);
    boolean existsByBatchId(String batchId);
}
