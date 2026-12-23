package com.crewsync.absence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "absences")
public class Absence {

    @Id
    private UUID id;

    @Column(name = "shift_id", nullable = false)
    private UUID shiftId;

    @Column(name = "employee_id", nullable = false)
    private UUID employeeId;

    @Column(name = "reason_notes", length = 400)
    private String reasonNotes;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 24)
    private AbsenceStatus status;

    @Column(name = "reported_by_user_id", nullable = false)
    private UUID reportedByUserId;

    @Column(name = "resolved_plan_id")
    private UUID resolvedPlanId;

    @Enumerated(EnumType.STRING)
    @Column(name = "outcome_status", length = 24)
    private OutcomeStatus outcomeStatus;

    @Column(name = "outcome_notes", length = 400)
    private String outcomeNotes;

    @Version
    @Column(name = "version", nullable = false)
    private int version;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Absence() {}

    public Absence(UUID id,
                   UUID shiftId,
                   UUID employeeId,
                   String reasonNotes,
                   AbsenceStatus status,
                   UUID reportedByUserId,
                   Instant now) {
        this.id = id;
        this.shiftId = shiftId;
        this.employeeId = employeeId;
        this.reasonNotes = reasonNotes;
        this.status = status;
        this.reportedByUserId = reportedByUserId;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void transitionTo(AbsenceStatus status, Instant now) {
        this.status = status;
        this.updatedAt = now;
    }

    public void resolve(UUID planId, Instant now) {
        this.status = AbsenceStatus.RESOLVED;
        this.resolvedPlanId = planId;
        this.updatedAt = now;
    }

    public void recordOutcome(OutcomeStatus outcomeStatus, String outcomeNotes, Instant now) {
        this.outcomeStatus = outcomeStatus;
        this.outcomeNotes = outcomeNotes;
        this.updatedAt = now;
    }

    public UUID getId() { return id; }
    public UUID getShiftId() { return shiftId; }
    public UUID getEmployeeId() { return employeeId; }
    public String getReasonNotes() { return reasonNotes; }
    public AbsenceStatus getStatus() { return status; }
    public UUID getReportedByUserId() { return reportedByUserId; }
    public UUID getResolvedPlanId() { return resolvedPlanId; }
    public OutcomeStatus getOutcomeStatus() { return outcomeStatus; }
    public String getOutcomeNotes() { return outcomeNotes; }
    public int getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
