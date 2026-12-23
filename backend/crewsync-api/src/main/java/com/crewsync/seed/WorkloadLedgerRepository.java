package com.crewsync.seed;

import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public interface WorkloadLedgerRepository extends JpaRepository<WorkloadLedger, UUID> {
    List<WorkloadLedger> findByEventDateBetween(LocalDate fromDate, LocalDate toDate);
    List<WorkloadLedger> findByEmployeeIdAndEventDateBetween(UUID employeeId, LocalDate fromDate, LocalDate toDate);
}
