package com.crewsync.absence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface AbsenceRepository extends JpaRepository<Absence, UUID> {

    List<Absence> findAllByOrderByCreatedAtDesc();

    List<Absence> findByStatusOrderByCreatedAtDesc(AbsenceStatus status);

    @Query("""
            SELECT COUNT(a) > 0 FROM Absence a
            WHERE a.shiftId = :shiftId
              AND a.status NOT IN :terminalStatuses
            """)
    boolean existsActiveForShift(@Param("shiftId") UUID shiftId,
                                 @Param("terminalStatuses") Collection<AbsenceStatus> terminalStatuses);
}
