package com.crewsync.scheduling;

import com.crewsync.workforce.Department;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Entity
@Table(name = "shifts")
public class Shift {

    @Id
    private UUID id;

    @Enumerated(EnumType.STRING)
    @Column(name = "department", nullable = false, length = 16)
    private Department department;

    @Column(name = "shift_date", nullable = false)
    private LocalDate shiftDate;

    @Column(name = "start_at", nullable = false)
    private Instant startAt;

    @Column(name = "end_at", nullable = false)
    private Instant endAt;

    @Column(name = "assigned_employee_id")
    private UUID assignedEmployeeId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private ShiftStatus status;

    @Column(name = "is_peak_shift", nullable = false)
    private boolean peakShift;

    @Version
    @Column(name = "version", nullable = false)
    private int version;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Shift() {}

    public Shift(UUID id,
                 Department department,
                 LocalDate shiftDate,
                 Instant startAt,
                 Instant endAt,
                 UUID assignedEmployeeId,
                 ShiftStatus status,
                 boolean peakShift,
                 Instant now) {
        this.id = id;
        this.department = department;
        this.shiftDate = shiftDate;
        this.startAt = startAt;
        this.endAt = endAt;
        this.assignedEmployeeId = assignedEmployeeId;
        this.status = status;
        this.peakShift = peakShift;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void update(Department department,
                       LocalDate shiftDate,
                       Instant startAt,
                       Instant endAt,
                       UUID assignedEmployeeId,
                       boolean peakShift,
                       Instant now) {
        this.department = department;
        this.shiftDate = shiftDate;
        this.startAt = startAt;
        this.endAt = endAt;
        this.assignedEmployeeId = assignedEmployeeId;
        this.peakShift = peakShift;
        this.updatedAt = now;
    }

    public void markDisrupted(Instant now) {
        this.status = ShiftStatus.DISRUPTED;
        this.updatedAt = now;
    }

    public void cancel(Instant now) {
        this.status = ShiftStatus.CANCELLED;
        this.updatedAt = now;
    }

    public void reassignTo(UUID employeeId, ShiftStatus newStatus, Instant now) {
        this.assignedEmployeeId = employeeId;
        this.status = newStatus;
        this.updatedAt = now;
    }

    public UUID getId() { return id; }
    public Department getDepartment() { return department; }
    public LocalDate getShiftDate() { return shiftDate; }
    public Instant getStartAt() { return startAt; }
    public Instant getEndAt() { return endAt; }
    public UUID getAssignedEmployeeId() { return assignedEmployeeId; }
    public ShiftStatus getStatus() { return status; }
    public boolean isPeakShift() { return peakShift; }
    public int getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
