package com.crewsync.workforce;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface ResponsibilityRepository extends JpaRepository<Responsibility, UUID> {
    boolean existsByCodeIgnoreCase(String code);
    Optional<Responsibility> findByCodeIgnoreCase(String code);
}
