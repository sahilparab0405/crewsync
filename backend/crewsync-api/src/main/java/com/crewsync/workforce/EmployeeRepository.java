package com.crewsync.workforce;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface EmployeeRepository extends JpaRepository<Employee, UUID> {
    boolean existsByEmployeeCodeIgnoreCase(String employeeCode);
    List<Employee> findAllByOrderByEmployeeCodeAsc();
}
