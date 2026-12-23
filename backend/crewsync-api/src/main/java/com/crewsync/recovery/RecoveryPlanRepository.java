package com.crewsync.recovery;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface RecoveryPlanRepository extends JpaRepository<RecoveryPlan, UUID> {

    List<RecoveryPlan> findByRecoveryRunIdOrderByRankOrderAsc(UUID recoveryRunId);

    List<RecoveryPlan> findByRecoveryRunIdIn(Collection<UUID> runIds);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM RecoveryPlan p WHERE p.id = :id")
    Optional<RecoveryPlan> findByIdForUpdate(@Param("id") UUID id);
}
