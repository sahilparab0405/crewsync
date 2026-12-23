package com.crewsync.recovery;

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
@Table(name = "consent_requests")
public class ConsentRequest {

    @Id
    private UUID id;

    @Column(name = "plan_id", nullable = false)
    private UUID planId;

    @Column(name = "employee_id", nullable = false)
    private UUID employeeId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    private ConsentStatus status;

    @Column(name = "prompt_summary", nullable = false, length = 500)
    private String promptSummary;

    @Column(name = "employee_note", length = 400)
    private String employeeNote;

    @Column(name = "requested_at", nullable = false)
    private Instant requestedAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "responded_at")
    private Instant respondedAt;

    @Version
    @Column(name = "version", nullable = false)
    private int version;

    protected ConsentRequest() {}

    public ConsentRequest(UUID id,
                          UUID planId,
                          UUID employeeId,
                          ConsentStatus status,
                          String promptSummary,
                          Instant requestedAt,
                          Instant expiresAt) {
        this.id = id;
        this.planId = planId;
        this.employeeId = employeeId;
        this.status = status;
        this.promptSummary = promptSummary;
        this.requestedAt = requestedAt;
        this.expiresAt = expiresAt;
    }

    public void respond(ConsentStatus decision, String note, Instant now) {
        this.status = decision;
        this.employeeNote = note;
        this.respondedAt = now;
    }

    public void expire() {
        this.status = ConsentStatus.EXPIRED;
    }

    public void cancel() {
        this.status = ConsentStatus.CANCELLED;
    }

    public UUID getId() { return id; }
    public UUID getPlanId() { return planId; }
    public UUID getEmployeeId() { return employeeId; }
    public ConsentStatus getStatus() { return status; }
    public String getPromptSummary() { return promptSummary; }
    public String getEmployeeNote() { return employeeNote; }
    public Instant getRequestedAt() { return requestedAt; }
    public Instant getExpiresAt() { return expiresAt; }
    public Instant getRespondedAt() { return respondedAt; }
    public int getVersion() { return version; }
}
