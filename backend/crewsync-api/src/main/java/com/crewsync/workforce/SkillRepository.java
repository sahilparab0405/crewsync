package com.crewsync.workforce;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface SkillRepository extends JpaRepository<Skill, UUID> {
    boolean existsByCodeIgnoreCase(String code);
    Optional<Skill> findByCodeIgnoreCase(String code);
}
