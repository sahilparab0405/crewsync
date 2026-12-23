package com.crewsync.recovery;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface RecoveryPlanChangeRepository extends JpaRepository<RecoveryPlanChange, UUID> {
    List<RecoveryPlanChange> findByPlanIdOrderByStepOrderAsc(UUID planId);
    List<RecoveryPlanChange> findByPlanIdInOrderByPlanIdAscStepOrderAsc(Collection<UUID> planIds);
}
