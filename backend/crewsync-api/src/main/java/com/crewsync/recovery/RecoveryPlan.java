package com.crewsync.recovery;

import com.crewsync.engine.api.PlanType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "recovery_plans")
public class RecoveryPlan {

    @Id
    private UUID id;

    @Column(name = "recovery_run_id", nullable = false)
    private UUID recoveryRunId;

    @Column(name = "rank_order", nullable = false)
    private short rankOrder;

    @Enumerated(EnumType.STRING)
    @Column(name = "plan_type", nullable = false, length = 24)
    private PlanType planType;

    @Column(name = "total_penalty", nullable = false, precision = 10, scale = 3)
    private BigDecimal totalPenalty;

    @Column(name = "overtime_minutes_added", nullable = false)
    private int overtimeMinutesAdded;

    @Column(name = "employees_affected_count", nullable = false)
    private short employeesAffectedCount;

    @Column(name = "changes_count", nullable = false)
    private short changesCount;

    @Column(name = "uncovered_duties_count", nullable = false)
    private short uncoveredDutiesCount;

    @Enumerated(EnumType.STRING)
    @Column(name = "approval_status", nullable = false, length = 24)
    private PlanApprovalStatus approvalStatus;

    @Column(name = "badge_label", nullable = false, length = 40)
    private String badgeLabel;

    @Column(name = "explanation_summary", nullable = false, columnDefinition = "text")
    private String explanationSummary;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "score_breakdown_json", nullable = false, columnDefinition = "jsonb")
    private String scoreBreakdownJson;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "base_schedule_snapshot_hash", nullable = false, length = 64, columnDefinition = "char(64)")
    private String baseScheduleSnapshotHash;

    @Column(name = "approved_by_user_id")
    private UUID approvedByUserId;

    @Column(name = "approved_at")
    private Instant approvedAt;

    @Version
    @Column(name = "version", nullable = false)
    private int version;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    protected RecoveryPlan() {}

    public RecoveryPlan(UUID id,
                        UUID recoveryRunId,
                        short rankOrder,
                        PlanType planType,
                        BigDecimal totalPenalty,
                        int overtimeMinutesAdded,
                        short employeesAffectedCount,
                        short changesCount,
                        short uncoveredDutiesCount,
                        PlanApprovalStatus approvalStatus,
                        String badgeLabel,
                        String explanationSummary,
                        String scoreBreakdownJson,
                        String baseScheduleSnapshotHash,
                        Instant now) {
        this.id = id;
        this.recoveryRunId = recoveryRunId;
        this.rankOrder = rankOrder;
        this.planType = planType;
        this.totalPenalty = totalPenalty;
        this.overtimeMinutesAdded = overtimeMinutesAdded;
        this.employeesAffectedCount = employeesAffectedCount;
        this.changesCount = changesCount;
        this.uncoveredDutiesCount = uncoveredDutiesCount;
        this.approvalStatus = approvalStatus;
        this.badgeLabel = badgeLabel;
        this.explanationSummary = explanationSummary;
        this.scoreBreakdownJson = scoreBreakdownJson;
        this.baseScheduleSnapshotHash = baseScheduleSnapshotHash;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void transitionTo(PlanApprovalStatus newStatus, Instant now) {
        this.approvalStatus = newStatus;
        this.updatedAt = now;
    }

    public void approveAndCommit(UUID approverUserId, Instant now) {
        this.approvalStatus = PlanApprovalStatus.APPROVED_COMMITTED;
        this.approvedByUserId = approverUserId;
        this.approvedAt = now;
        this.updatedAt = now;
    }

    public UUID getId() { return id; }
    public UUID getRecoveryRunId() { return recoveryRunId; }
    public short getRankOrder() { return rankOrder; }
    public PlanType getPlanType() { return planType; }
    public BigDecimal getTotalPenalty() { return totalPenalty; }
    public int getOvertimeMinutesAdded() { return overtimeMinutesAdded; }
    public short getEmployeesAffectedCount() { return employeesAffectedCount; }
    public short getChangesCount() { return changesCount; }
    public short getUncoveredDutiesCount() { return uncoveredDutiesCount; }
    public PlanApprovalStatus getApprovalStatus() { return approvalStatus; }
    public String getBadgeLabel() { return badgeLabel; }
    public String getExplanationSummary() { return explanationSummary; }
    public String getScoreBreakdownJson() { return scoreBreakdownJson; }
    public String getBaseScheduleSnapshotHash() { return baseScheduleSnapshotHash; }
    public UUID getApprovedByUserId() { return approvedByUserId; }
    public Instant getApprovedAt() { return approvedAt; }
    public int getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
