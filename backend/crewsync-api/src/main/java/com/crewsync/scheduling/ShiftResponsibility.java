package com.crewsync.scheduling;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.UUID;

@Entity
@Table(name = "shift_responsibilities")
public class ShiftResponsibility {

    @Id
    private UUID id;

    @Column(name = "shift_id", nullable = false)
    private UUID shiftId;

    @Column(name = "responsibility_id", nullable = false)
    private UUID responsibilityId;

    @Column(name = "assigned_employee_id")
    private UUID assignedEmployeeId;

    @Enumerated(EnumType.STRING)
    @Column(name = "coverage_status", nullable = false, length = 16)
    private CoverageStatus coverageStatus;

    protected ShiftResponsibility() {}

    public ShiftResponsibility(UUID id,
                               UUID shiftId,
                               UUID responsibilityId,
                               UUID assignedEmployeeId,
                               CoverageStatus coverageStatus) {
        this.id = id;
        this.shiftId = shiftId;
        this.responsibilityId = responsibilityId;
        this.assignedEmployeeId = assignedEmployeeId;
        this.coverageStatus = coverageStatus;
    }

    public void updateAssignment(UUID assignedEmployeeId, CoverageStatus coverageStatus) {
        this.assignedEmployeeId = assignedEmployeeId;
        this.coverageStatus = coverageStatus;
    }

    public void markUncovered() {
        this.coverageStatus = CoverageStatus.UNCOVERED;
    }

    public UUID getId() { return id; }
    public UUID getShiftId() { return shiftId; }
    public UUID getResponsibilityId() { return responsibilityId; }
    public UUID getAssignedEmployeeId() { return assignedEmployeeId; }
    public CoverageStatus getCoverageStatus() { return coverageStatus; }
}
