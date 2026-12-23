package com.crewsync.seed;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Minimal entity mapping for the approved workload_ledger table, used in Phase 3
 * solely to seed historical rolling fairness rows for the Harbour Hearth Bistro demo.
 * Full fairness summary queries and recovery ledger writes belong to Phase 4.
 */
@Entity
@Table(name = "workload_ledger")
public class WorkloadLedger {

    @Id
    private UUID id;

    @Column(name = "employee_id", nullable = false)
    private UUID employeeId;

    @Column(name = "event_date", nullable = false)
    private LocalDate eventDate;

    @Column(name = "shift_id")
    private UUID shiftId;

    @Column(name = "source_type", nullable = false, length = 24)
    private String sourceType;

    @Column(name = "minutes_delta", nullable = false)
    private int minutesDelta;

    @Column(name = "plan_id")
    private UUID planId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected WorkloadLedger() {}

    public WorkloadLedger(UUID id,
                          UUID employeeId,
                          LocalDate eventDate,
                          UUID shiftId,
                          String sourceType,
                          int minutesDelta,
                          UUID planId,
                          Instant createdAt) {
        this.id = id;
        this.employeeId = employeeId;
        this.eventDate = eventDate;
        this.shiftId = shiftId;
        this.sourceType = sourceType;
        this.minutesDelta = minutesDelta;
        this.planId = planId;
        this.createdAt = createdAt;
    }

    public UUID getId() { return id; }
    public UUID getEmployeeId() { return employeeId; }
    public LocalDate getEventDate() { return eventDate; }
    public UUID getShiftId() { return shiftId; }
    public String getSourceType() { return sourceType; }
    public int getMinutesDelta() { return minutesDelta; }
    public UUID getPlanId() { return planId; }
    public Instant getCreatedAt() { return createdAt; }
}
