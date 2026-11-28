package com.medchain.recall;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface RecallAffectedOrgRepository extends JpaRepository<RecallAffectedOrg, UUID> {
    Optional<RecallAffectedOrg> findByRecallCaseIdAndOrganizationId(String recallId, UUID organizationId);
}
