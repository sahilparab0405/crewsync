package com.crewsync.recovery;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ConsentRequestRepository extends JpaRepository<ConsentRequest, UUID> {

    List<ConsentRequest> findByPlanIdOrderByRequestedAtAscEmployeeIdAsc(UUID planId);

    List<ConsentRequest> findByEmployeeIdOrderByRequestedAtDesc(UUID employeeId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM ConsentRequest c WHERE c.id = :id")
    Optional<ConsentRequest> findByIdForUpdate(@Param("id") UUID id);
}
