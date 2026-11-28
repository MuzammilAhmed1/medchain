package com.medchain.coldchain;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface ColdChainSimulationRepository extends JpaRepository<ColdChainSimulation, UUID> {
    Optional<ColdChainSimulation> findByBatchId(String batchId);
    List<ColdChainSimulation> findByStatus(String status);
}
