package com.crewsync.recovery;

import com.crewsync.engine.api.RunStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "recovery_runs")
public class RecoveryRun {

    @Id
    private UUID id;

    @Column(name = "absence_id", nullable = false)
    private UUID absenceId;

    @Column(name = "triggered_by_user_id", nullable = false)
    private UUID triggeredByUserId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 24)
    private RunStatus status;

    @Column(name = "engine_version", nullable = false, length = 24)
    private String engineVersion;

    @Column(name = "max_chain_depth", nullable = false)
    private short maxChainDepth;

    @Column(name = "evaluated_nodes", nullable = false)
    private int evaluatedNodes;

    @Column(name = "duration_ms", nullable = false)
    private int durationMs;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "base_schedule_snapshot_hash", nullable = false, length = 64, columnDefinition = "char(64)")
    private String baseScheduleSnapshotHash;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "diagnostics_json", nullable = false, columnDefinition = "jsonb")
    private String diagnosticsJson;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected RecoveryRun() {}

    public RecoveryRun(UUID id,
                       UUID absenceId,
                       UUID triggeredByUserId,
                       RunStatus status,
                       String engineVersion,
                       short maxChainDepth,
                       int evaluatedNodes,
                       int durationMs,
                       String baseScheduleSnapshotHash,
                       String diagnosticsJson,
                       Instant createdAt) {
        this.id = id;
        this.absenceId = absenceId;
        this.triggeredByUserId = triggeredByUserId;
        this.status = status;
        this.engineVersion = engineVersion;
        this.maxChainDepth = maxChainDepth;
        this.evaluatedNodes = evaluatedNodes;
        this.durationMs = durationMs;
        this.baseScheduleSnapshotHash = baseScheduleSnapshotHash;
        this.diagnosticsJson = diagnosticsJson;
        this.createdAt = createdAt;
    }

    public UUID getId() { return id; }
    public UUID getAbsenceId() { return absenceId; }
    public UUID getTriggeredByUserId() { return triggeredByUserId; }
    public RunStatus getStatus() { return status; }
    public String getEngineVersion() { return engineVersion; }
    public short getMaxChainDepth() { return maxChainDepth; }
    public int getEvaluatedNodes() { return evaluatedNodes; }
    public int getDurationMs() { return durationMs; }
    public String getBaseScheduleSnapshotHash() { return baseScheduleSnapshotHash; }
    public String getDiagnosticsJson() { return diagnosticsJson; }
    public Instant getCreatedAt() { return createdAt; }
}
