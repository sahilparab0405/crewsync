package com.crewsync.scheduling;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface ShiftResponsibilityRepository extends JpaRepository<ShiftResponsibility, UUID> {
    List<ShiftResponsibility> findByShiftId(UUID shiftId);
    List<ShiftResponsibility> findByShiftIdIn(Collection<UUID> shiftIds);
}
