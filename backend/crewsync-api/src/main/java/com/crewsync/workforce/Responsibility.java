package com.crewsync.workforce;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.UUID;

@Entity
@Table(name = "responsibilities")
public class Responsibility {

    @Id
    private UUID id;

    @Column(name = "code", nullable = false, unique = true, length = 40)
    private String code;

    @Column(name = "name", nullable = false, length = 100)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "department", nullable = false, length = 16)
    private Department department;

    @Enumerated(EnumType.STRING)
    @Column(name = "criticality", nullable = false, length = 16)
    private Criticality criticality;

    @Column(name = "required_skill_id")
    private UUID requiredSkillId;

    @Column(name = "min_proficiency", nullable = false)
    private short minProficiency;

    @Column(name = "requires_certification", nullable = false)
    private boolean requiresCertification;

    @Column(name = "can_share_on_duty", nullable = false)
    private boolean canShareOnDuty;

    protected Responsibility() {}

    public Responsibility(UUID id,
                          String code,
                          String name,
                          Department department,
                          Criticality criticality,
                          UUID requiredSkillId,
                          short minProficiency,
                          boolean requiresCertification,
                          boolean canShareOnDuty) {
        this.id = id;
        this.code = code;
        this.name = name;
        this.department = department;
        this.criticality = criticality;
        this.requiredSkillId = requiredSkillId;
        this.minProficiency = minProficiency;
        this.requiresCertification = requiresCertification;
        this.canShareOnDuty = canShareOnDuty;
    }

    public UUID getId() { return id; }
    public String getCode() { return code; }
    public String getName() { return name; }
    public Department getDepartment() { return department; }
    public Criticality getCriticality() { return criticality; }
    public UUID getRequiredSkillId() { return requiredSkillId; }
    public short getMinProficiency() { return minProficiency; }
    public boolean isRequiresCertification() { return requiresCertification; }
    public boolean isCanShareOnDuty() { return canShareOnDuty; }
}
