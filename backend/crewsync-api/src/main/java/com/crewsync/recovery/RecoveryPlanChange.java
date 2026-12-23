package com.crewsync.recovery;

import com.crewsync.engine.api.ChangeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.UUID;

@Entity
@Table(name = "recovery_plan_changes")
public class RecoveryPlanChange {

    @Id
    private UUID id;

    @Column(name = "plan_id", nullable = false)
    private UUID planId;

    @Column(name = "step_order", nullable = false)
    private short stepOrder;

    @Enumerated(EnumType.STRING)
    @Column(name = "change_type", nullable = false, length = 28)
    private ChangeType changeType;

    @Column(name = "shift_id", nullable = false)
    private UUID shiftId;

    @Column(name = "shift_responsibility_id")
    private UUID shiftResponsibilityId;

    @Column(name = "from_employee_id")
    private UUID fromEmployeeId;

    @Column(name = "to_employee_id")
    private UUID toEmployeeId;

    @Column(name = "delta_minutes", nullable = false)
    private int deltaMinutes;

    @Column(name = "impact_reason", nullable = false, length = 300)
    private String impactReason;

    protected RecoveryPlanChange() {}

    public RecoveryPlanChange(UUID id,
                              UUID planId,
                              short stepOrder,
                              ChangeType changeType,
                              UUID shiftId,
                              UUID shiftResponsibilityId,
                              UUID fromEmployeeId,
                              UUID toEmployeeId,
                              int deltaMinutes,
                              String impactReason) {
        this.id = id;
        this.planId = planId;
        this.stepOrder = stepOrder;
        this.changeType = changeType;
        this.shiftId = shiftId;
        this.shiftResponsibilityId = shiftResponsibilityId;
        this.fromEmployeeId = fromEmployeeId;
        this.toEmployeeId = toEmployeeId;
        this.deltaMinutes = deltaMinutes;
        this.impactReason = impactReason;
    }

    public UUID getId() { return id; }
    public UUID getPlanId() { return planId; }
    public short getStepOrder() { return stepOrder; }
    public ChangeType getChangeType() { return changeType; }
    public UUID getShiftId() { return shiftId; }
    public UUID getShiftResponsibilityId() { return shiftResponsibilityId; }
    public UUID getFromEmployeeId() { return fromEmployeeId; }
    public UUID getToEmployeeId() { return toEmployeeId; }
    public int getDeltaMinutes() { return deltaMinutes; }
    public String getImpactReason() { return impactReason; }
}
