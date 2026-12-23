package com.crewsync.workforce;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface EmployeeSkillRepository extends JpaRepository<EmployeeSkill, EmployeeSkill.EmployeeSkillId> {
    List<EmployeeSkill> findByIdEmployeeId(UUID employeeId);
    List<EmployeeSkill> findByIdEmployeeIdIn(Collection<UUID> employeeIds);
}
