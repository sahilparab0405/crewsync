package com.crewsync.workforce;

import com.crewsync.shared.ApiException;
import com.crewsync.shared.AuditService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class ResponsibilityService {

    private final ResponsibilityRepository responsibilityRepository;
    private final SkillRepository skillRepository;
    private final AuditService auditService;

    public ResponsibilityService(ResponsibilityRepository responsibilityRepository,
                                 SkillRepository skillRepository,
                                 AuditService auditService) {
        this.responsibilityRepository = responsibilityRepository;
        this.skillRepository = skillRepository;
        this.auditService = auditService;
    }

    @Transactional(readOnly = true)
    public List<WorkforceDtos.ResponsibilityResponse> listAll() {
        List<Responsibility> responsibilities = responsibilityRepository.findAll(Sort.by(Sort.Direction.ASC, "code"));
        Map<UUID, String> skillCodes = skillRepository.findAll().stream()
                .collect(Collectors.toMap(Skill::getId, Skill::getCode));
        return responsibilities.stream()
                .map(r -> WorkforceDtos.ResponsibilityResponse.from(
                        r, r.getRequiredSkillId() == null ? null : skillCodes.get(r.getRequiredSkillId())))
                .toList();
    }

    @Transactional
    public WorkforceDtos.ResponsibilityResponse create(WorkforceDtos.CreateResponsibilityRequest request,
                                                       UUID actorUserId) {
        String code = request.code().trim().toUpperCase();
        if (responsibilityRepository.existsByCodeIgnoreCase(code)) {
            throw ApiException.conflict("DUPLICATE_CODE", "Responsibility code '" + code + "' already exists.");
        }

        String skillCode = null;
        if (request.requiresCertification() && request.requiredSkillId() == null) {
            throw ApiException.businessRule(
                    "INVALID_RESPONSIBILITY",
                    "A responsibility that requires certification must specify a requiredSkillId."
            );
        }
        if (request.requiredSkillId() != null) {
            Skill skill = skillRepository.findById(request.requiredSkillId())
                    .orElseThrow(() -> ApiException.notFound("Required skill not found: " + request.requiredSkillId()));
            if (request.requiresCertification() && !skill.isCertification()) {
                throw ApiException.businessRule(
                        "INVALID_RESPONSIBILITY",
                        "Skill '" + skill.getCode() + "' is not marked as a certification skill."
                );
            }
            skillCode = skill.getCode();
        }

        Responsibility responsibility = new Responsibility(
                UUID.randomUUID(),
                code,
                request.name().trim(),
                request.department(),
                request.criticality(),
                request.requiredSkillId(),
                request.minProficiency(),
                request.requiresCertification(),
                request.canShareOnDuty()
        );
        try {
            responsibilityRepository.saveAndFlush(responsibility);
        } catch (DataIntegrityViolationException ex) {
            throw ApiException.conflict("DUPLICATE_CODE", "Responsibility code '" + code + "' already exists.");
        }
        WorkforceDtos.ResponsibilityResponse response = WorkforceDtos.ResponsibilityResponse.from(responsibility, skillCode);
        auditService.record(actorUserId, "RESPONSIBILITY_CREATED", "RESPONSIBILITY", responsibility.getId(), null, response);
        return response;
    }
}
