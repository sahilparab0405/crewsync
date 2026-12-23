package com.crewsync.workforce;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import java.io.Serializable;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

@Entity
@Table(name = "employee_skills")
public class EmployeeSkill {

    @Embeddable
    public static class EmployeeSkillId implements Serializable {
        @Column(name = "employee_id", nullable = false)
        private UUID employeeId;

        @Column(name = "skill_id", nullable = false)
        private UUID skillId;

        protected EmployeeSkillId() {}

        public EmployeeSkillId(UUID employeeId, UUID skillId) {
            this.employeeId = employeeId;
            this.skillId = skillId;
        }

        public UUID getEmployeeId() { return employeeId; }
        public UUID getSkillId() { return skillId; }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof EmployeeSkillId that)) return false;
            return Objects.equals(employeeId, that.employeeId) && Objects.equals(skillId, that.skillId);
        }

        @Override
        public int hashCode() {
            return Objects.hash(employeeId, skillId);
        }
    }

    @EmbeddedId
    private EmployeeSkillId id;

    @Column(name = "proficiency_level", nullable = false)
    private short proficiencyLevel;

    @Column(name = "certified", nullable = false)
    private boolean certified;

    @Column(name = "expires_at")
    private LocalDate expiresAt;

    protected EmployeeSkill() {}

    public EmployeeSkill(UUID employeeId, UUID skillId, short proficiencyLevel, boolean certified, LocalDate expiresAt) {
        this.id = new EmployeeSkillId(employeeId, skillId);
        this.proficiencyLevel = proficiencyLevel;
        this.certified = certified;
        this.expiresAt = expiresAt;
    }

    public void update(short proficiencyLevel, boolean certified, LocalDate expiresAt) {
        this.proficiencyLevel = proficiencyLevel;
        this.certified = certified;
        this.expiresAt = expiresAt;
    }

    public EmployeeSkillId getId() { return id; }
    public UUID getEmployeeId() { return id.getEmployeeId(); }
    public UUID getSkillId() { return id.getSkillId(); }
    public short getProficiencyLevel() { return proficiencyLevel; }
    public boolean isCertified() { return certified; }
    public LocalDate getExpiresAt() { return expiresAt; }
}
