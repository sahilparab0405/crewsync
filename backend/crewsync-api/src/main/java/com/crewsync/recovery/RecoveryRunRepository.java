package com.crewsync.recovery;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface RecoveryRunRepository extends JpaRepository<RecoveryRun, UUID> {
    List<RecoveryRun> findByAbsenceIdOrderByCreatedAtDesc(UUID absenceId);
}
