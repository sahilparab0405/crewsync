package com.crewsync.workforce;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface EmployeeAvailabilityRepository extends JpaRepository<EmployeeAvailability, UUID> {
    List<EmployeeAvailability> findByEmployeeIdOrderByWindowTypeAscDayOfWeekAscSpecificDateAscStartTimeAsc(UUID employeeId);
    List<EmployeeAvailability> findByEmployeeIdIn(Collection<UUID> employeeIds);
    Optional<EmployeeAvailability> findByIdAndEmployeeId(UUID id, UUID employeeId);
}
