package com.crewsync.scheduling;

import com.crewsync.workforce.Department;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface ShiftRepository extends JpaRepository<Shift, UUID> {

    @Query("""
            SELECT s FROM Shift s
            WHERE s.shiftDate >= :fromDate
              AND s.shiftDate <= :toDate
              AND (:department IS NULL OR s.department = :department)
              AND (:employeeId IS NULL OR s.assignedEmployeeId = :employeeId)
            ORDER BY s.startAt ASC, s.id ASC
            """)
    List<Shift> findByFilters(@Param("fromDate") LocalDate fromDate,
                              @Param("toDate") LocalDate toDate,
                              @Param("department") Department department,
                              @Param("employeeId") UUID employeeId);

    @Query("""
            SELECT s FROM Shift s
            WHERE s.assignedEmployeeId = :employeeId
              AND s.status <> com.crewsync.scheduling.ShiftStatus.CANCELLED
              AND (:excludeShiftId IS NULL OR s.id <> :excludeShiftId)
              AND s.startAt < :endAt
              AND s.endAt > :startAt
            """)
    List<Shift> findOverlappingActiveShifts(@Param("employeeId") UUID employeeId,
                                            @Param("startAt") Instant startAt,
                                            @Param("endAt") Instant endAt,
                                            @Param("excludeShiftId") UUID excludeShiftId);

    @Query("""
            SELECT s FROM Shift s
            WHERE s.status <> com.crewsync.scheduling.ShiftStatus.CANCELLED
              AND s.shiftDate >= :fromDate
              AND s.shiftDate <= :toDate
            ORDER BY s.id ASC
            """)
    List<Shift> findActiveInDateWindow(@Param("fromDate") LocalDate fromDate,
                                       @Param("toDate") LocalDate toDate);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM Shift s WHERE s.id IN :ids ORDER BY s.id ASC")
    List<Shift> findByIdInOrderByIdAscForUpdate(@Param("ids") Collection<UUID> ids);
}
