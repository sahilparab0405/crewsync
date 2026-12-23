package com.crewsync.workforce;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;

@Entity
@Table(name = "employee_availability")
public class EmployeeAvailability {

    @Id
    private UUID id;

    @Column(name = "employee_id", nullable = false)
    private UUID employeeId;

    @Enumerated(EnumType.STRING)
    @Column(name = "window_type", nullable = false, length = 24)
    private AvailabilityType windowType;

    @Column(name = "day_of_week")
    private Short dayOfWeek;

    @Column(name = "specific_date")
    private LocalDate specificDate;

    @Column(name = "start_time", nullable = false)
    private LocalTime startTime;

    @Column(name = "end_time", nullable = false)
    private LocalTime endTime;

    @Column(name = "notes", length = 200)
    private String notes;

    protected EmployeeAvailability() {}

    public EmployeeAvailability(UUID id,
                                UUID employeeId,
                                AvailabilityType windowType,
                                Short dayOfWeek,
                                LocalDate specificDate,
                                LocalTime startTime,
                                LocalTime endTime,
                                String notes) {
        this.id = id;
        this.employeeId = employeeId;
        this.windowType = windowType;
        this.dayOfWeek = dayOfWeek;
        this.specificDate = specificDate;
        this.startTime = startTime;
        this.endTime = endTime;
        this.notes = notes;
    }

    public UUID getId() { return id; }
    public UUID getEmployeeId() { return employeeId; }
    public AvailabilityType getWindowType() { return windowType; }
    public Short getDayOfWeek() { return dayOfWeek; }
    public LocalDate getSpecificDate() { return specificDate; }
    public LocalTime getStartTime() { return startTime; }
    public LocalTime getEndTime() { return endTime; }
    public String getNotes() { return notes; }
}
