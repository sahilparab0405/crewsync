package com.crewsync.workforce;

import com.crewsync.shared.ApiException;
import com.crewsync.shared.AuditService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
public class SkillService {

    private final SkillRepository skillRepository;
    private final AuditService auditService;

    public SkillService(SkillRepository skillRepository, AuditService auditService) {
        this.skillRepository = skillRepository;
        this.auditService = auditService;
    }

    @Transactional(readOnly = true)
    public List<WorkforceDtos.SkillResponse> listAll() {
        return skillRepository.findAll(Sort.by(Sort.Direction.ASC, "code")).stream()
                .map(WorkforceDtos.SkillResponse::from)
                .toList();
    }

    @Transactional
    public WorkforceDtos.SkillResponse create(WorkforceDtos.CreateSkillRequest request, UUID actorUserId) {
        String code = request.code().trim().toUpperCase();
        if (skillRepository.existsByCodeIgnoreCase(code)) {
            throw ApiException.conflict("DUPLICATE_CODE", "Skill code '" + code + "' already exists.");
        }
        Skill skill = new Skill(UUID.randomUUID(), code, request.name().trim(), request.isCertification());
        try {
            skillRepository.saveAndFlush(skill);
        } catch (DataIntegrityViolationException ex) {
            throw ApiException.conflict("DUPLICATE_CODE", "Skill code '" + code + "' already exists.");
        }
        WorkforceDtos.SkillResponse response = WorkforceDtos.SkillResponse.from(skill);
        auditService.record(actorUserId, "SKILL_CREATED", "SKILL", skill.getId(), null, response);
        return response;
    }
}
