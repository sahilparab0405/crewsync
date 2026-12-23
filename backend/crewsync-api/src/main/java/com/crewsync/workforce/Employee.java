package com.crewsync.workforce;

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
@Table(name = "employees")
public class Employee {

    @Id
    private UUID id;

    @Column(name = "employee_code", nullable = false, unique = true, length = 24)
    private String employeeCode;

    @Column(name = "full_name", nullable = false, length = 120)
    private String fullName;

    @Enumerated(EnumType.STRING)
    @Column(name = "department", nullable = false, length = 16)
    private Department department;

    @Column(name = "target_weekly_minutes", nullable = false)
    private int targetWeeklyMinutes;

    @Column(name = "max_weekly_minutes_override")
    private Integer maxWeeklyMinutesOverride;

    @Column(name = "active", nullable = false)
    private boolean active;

    @Version
    @Column(name = "version", nullable = false)
    private int version;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected Employee() {}

    public Employee(UUID id,
                    String employeeCode,
                    String fullName,
                    Department department,
                    int targetWeeklyMinutes,
                    Integer maxWeeklyMinutesOverride,
                    boolean active,
                    Instant now) {
        this.id = id;
        this.employeeCode = employeeCode;
        this.fullName = fullName;
        this.department = department;
        this.targetWeeklyMinutes = targetWeeklyMinutes;
        this.maxWeeklyMinutesOverride = maxWeeklyMinutesOverride;
        this.active = active;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void update(String fullName,
                       Department department,
                       int targetWeeklyMinutes,
                       Integer maxWeeklyMinutesOverride,
                       boolean active,
                       Instant now) {
        this.fullName = fullName;
        this.department = department;
        this.targetWeeklyMinutes = targetWeeklyMinutes;
        this.maxWeeklyMinutesOverride = maxWeeklyMinutesOverride;
        this.active = active;
        this.updatedAt = now;
    }

    public UUID getId() { return id; }
    public String getEmployeeCode() { return employeeCode; }
    public String getFullName() { return fullName; }
    public Department getDepartment() { return department; }
    public int getTargetWeeklyMinutes() { return targetWeeklyMinutes; }
    public Integer getMaxWeeklyMinutesOverride() { return maxWeeklyMinutesOverride; }
    public boolean isActive() { return active; }
    public int getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
