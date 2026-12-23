package com.crewsync.workforce;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.UUID;

@Entity
@Table(name = "skills")
public class Skill {

    @Id
    private UUID id;

    @Column(name = "code", nullable = false, unique = true, length = 40)
    private String code;

    @Column(name = "name", nullable = false, length = 80)
    private String name;

    @Column(name = "is_certification", nullable = false)
    private boolean certification;

    protected Skill() {}

    public Skill(UUID id, String code, String name, boolean certification) {
        this.id = id;
        this.code = code;
        this.name = name;
        this.certification = certification;
    }

    public UUID getId() { return id; }
    public String getCode() { return code; }
    public String getName() { return name; }
    public boolean isCertification() { return certification; }
}
