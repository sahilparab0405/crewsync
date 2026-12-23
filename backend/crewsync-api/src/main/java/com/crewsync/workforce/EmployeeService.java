package com.crewsync.workforce;

import com.crewsync.settings.RestaurantSettingsRepository;
import com.crewsync.shared.ApiException;
import com.crewsync.shared.AuditService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class EmployeeService {

    private final EmployeeRepository employeeRepository;
    private final EmployeeSkillRepository employeeSkillRepository;
    private final EmployeeAvailabilityRepository availabilityRepository;
    private final SkillRepository skillRepository;
    private final RestaurantSettingsRepository settingsRepository;
    private final AuditService auditService;
    private final Clock clock;

    public EmployeeService(EmployeeRepository employeeRepository,
                           EmployeeSkillRepository employeeSkillRepository,
                           EmployeeAvailabilityRepository availabilityRepository,
                           SkillRepository skillRepository,
                           RestaurantSettingsRepository settingsRepository,
                           AuditService auditService,
                           Clock clock) {
        this.employeeRepository = employeeRepository;
        this.employeeSkillRepository = employeeSkillRepository;
        this.availabilityRepository = availabilityRepository;
        this.skillRepository = skillRepository;
        this.settingsRepository = settingsRepository;
        this.auditService = auditService;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<WorkforceDtos.EmployeeResponse> listForManager(Department department, Boolean active) {
        List<Employee> employees = employeeRepository.findAllByOrderByEmployeeCodeAsc().stream()
                .filter(e -> department == null || e.getDepartment() == department)
                .filter(e -> active == null || e.isActive() == active)
                .toList();
        return toResponsesBatched(employees);
    }

    @Transactional(readOnly = true)
    public List<WorkforceDtos.EmployeeResponse> listSelf(UUID employeeId) {
        return employeeRepository.findById(employeeId)
                .map(e -> toResponsesBatched(List.of(e)))
                .orElseGet(List::of);
    }

    @Transactional(readOnly = true)
    public WorkforceDtos.EmployeeResponse getById(UUID employeeId) {
        Employee employee = employeeRepository.findById(employeeId)
                .orElseThrow(() -> ApiException.notFound("Employee not found: " + employeeId));
        return toResponsesBatched(List.of(employee)).get(0);
    }

    @Transactional
    public WorkforceDtos.EmployeeResponse create(WorkforceDtos.CreateEmployeeRequest request, UUID actorUserId) {
        lockSnapshotFence();
        String code = request.employeeCode().trim();
        if (employeeRepository.existsByEmployeeCodeIgnoreCase(code)) {
            throw ApiException.conflict("DUPLICATE_CODE", "Employee code '" + code + "' already exists.");
        }
        Instant now = Instant.now(clock);
        Employee employee = new Employee(
                UUID.randomUUID(),
                code,
                request.fullName().trim(),
                request.department(),
                request.targetWeeklyMinutes(),
                request.maxWeeklyMinutesOverride(),
                request.active(),
                now
        );
        try {
            employeeRepository.saveAndFlush(employee);
        } catch (DataIntegrityViolationException ex) {
            throw ApiException.conflict("DUPLICATE_CODE", "Employee code '" + code + "' already exists.");
        }
        WorkforceDtos.EmployeeResponse response = WorkforceDtos.EmployeeResponse.from(employee, List.of());
        auditService.record(actorUserId, "EMPLOYEE_CREATED", "EMPLOYEE", employee.getId(), null, response);
        return response;
    }

    @Transactional
    public WorkforceDtos.EmployeeResponse update(UUID employeeId,
                                                 WorkforceDtos.UpdateEmployeeRequest request,
                                                 UUID actorUserId) {
        lockSnapshotFence();
        Employee employee = employeeRepository.findById(employeeId)
                .orElseThrow(() -> ApiException.notFound("Employee not found: " + employeeId));

        if (!request.expectedVersion().equals(employee.getVersion())) {
            throw ApiException.conflict(
                    "OPTIMISTIC_LOCK_CONFLICT",
                    "Employee was modified by another request. Expected version " + request.expectedVersion()
                            + " but current version is " + employee.getVersion() + "."
            );
        }

        WorkforceDtos.EmployeeResponse before = toResponsesBatched(List.of(employee)).get(0);
        employee.update(
                request.fullName().trim(),
                request.department(),
                request.targetWeeklyMinutes(),
                request.maxWeeklyMinutesOverride(),
                request.active(),
                Instant.now(clock)
        );
        try {
            employeeRepository.saveAndFlush(employee);
        } catch (ObjectOptimisticLockingFailureException ex) {
            throw ApiException.conflict(
                    "OPTIMISTIC_LOCK_CONFLICT",
                    "Employee was concurrently updated. Reload and retry."
            );
        }
        WorkforceDtos.EmployeeResponse after = toResponsesBatched(List.of(employee)).get(0);
        auditService.record(actorUserId, "EMPLOYEE_UPDATED", "EMPLOYEE", employee.getId(), before, after);
        return after;
    }

    @Transactional
    public List<WorkforceDtos.EmployeeSkillResponse> upsertSkills(UUID employeeId,
                                                                  WorkforceDtos.UpsertEmployeeSkillsRequest request,
                                                                  UUID actorUserId) {
        lockSnapshotFence();
        if (!employeeRepository.existsById(employeeId)) {
            throw ApiException.notFound("Employee not found: " + employeeId);
        }

        Set<UUID> seenSkillIds = new HashSet<>();
        for (WorkforceDtos.EmployeeSkillGrantRequest grant : request.skills()) {
            if (!seenSkillIds.add(grant.skillId())) {
                throw ApiException.businessRule(
                        "DUPLICATE_SKILL_IN_REQUEST",
                        "Duplicate skillId in request: " + grant.skillId()
                );
            }
        }

        Map<UUID, Skill> skillsById = skillRepository.findAllById(seenSkillIds).stream()
                .collect(Collectors.toMap(Skill::getId, Function.identity()));
        for (UUID skillId : seenSkillIds) {
            if (!skillsById.containsKey(skillId)) {
                throw ApiException.notFound("Skill not found: " + skillId);
            }
        }

        Map<UUID, EmployeeSkill> existing = employeeSkillRepository.findByIdEmployeeId(employeeId).stream()
                .collect(Collectors.toMap(EmployeeSkill::getSkillId, Function.identity()));
        List<WorkforceDtos.EmployeeSkillResponse> before = existing.values().stream()
                .map(es -> toSkillResponse(es, skillsById.getOrDefault(es.getSkillId(), null)))
                .filter(r -> r != null)
                .toList();

        List<EmployeeSkill> toSave = new ArrayList<>();
        for (WorkforceDtos.EmployeeSkillGrantRequest grant : request.skills()) {
            Skill skill = skillsById.get(grant.skillId());
            if (grant.certified() && !skill.isCertification()) {
                throw ApiException.businessRule(
                        "INVALID_SKILL_GRANT",
                        "Skill '" + skill.getCode() + "' is not a certification skill."
                );
            }
            EmployeeSkill current = existing.get(grant.skillId());
            if (current != null) {
                current.update(grant.proficiencyLevel(), grant.certified(), grant.expiresAt());
                toSave.add(current);
            } else {
                toSave.add(new EmployeeSkill(
                        employeeId, grant.skillId(), grant.proficiencyLevel(), grant.certified(), grant.expiresAt()
                ));
            }
        }
        employeeSkillRepository.saveAllAndFlush(toSave);

        List<WorkforceDtos.EmployeeSkillResponse> after = buildSkillResponses(employeeId);
        auditService.record(actorUserId, "EMPLOYEE_SKILLS_UPDATED", "EMPLOYEE", employeeId, before, after);
        return after;
    }

    @Transactional(readOnly = true)
    public List<WorkforceDtos.AvailabilityWindowResponse> listAvailability(UUID employeeId) {
        if (!employeeRepository.existsById(employeeId)) {
            throw ApiException.notFound("Employee not found: " + employeeId);
        }
        return availabilityRepository
                .findByEmployeeIdOrderByWindowTypeAscDayOfWeekAscSpecificDateAscStartTimeAsc(employeeId)
                .stream()
                .map(WorkforceDtos.AvailabilityWindowResponse::from)
                .toList();
    }

    @Transactional
    public WorkforceDtos.AvailabilityWindowResponse addAvailability(UUID employeeId,
                                                                    WorkforceDtos.CreateAvailabilityRequest request,
                                                                    UUID actorUserId) {
        lockSnapshotFence();
        if (!employeeRepository.existsById(employeeId)) {
            throw ApiException.notFound("Employee not found: " + employeeId);
        }
        validateAvailabilityWindow(request);

        EmployeeAvailability window = new EmployeeAvailability(
                UUID.randomUUID(),
                employeeId,
                request.windowType(),
                request.dayOfWeek(),
                request.specificDate(),
                request.startTime(),
                request.endTime(),
                request.notes() == null ? null : request.notes().trim()
        );
        availabilityRepository.saveAndFlush(window);
        WorkforceDtos.AvailabilityWindowResponse response = WorkforceDtos.AvailabilityWindowResponse.from(window);
        auditService.record(actorUserId, "AVAILABILITY_CREATED", "EMPLOYEE_AVAILABILITY", window.getId(), null, response);
        return response;
    }

    @Transactional
    public void deleteAvailability(UUID employeeId, UUID windowId, UUID actorUserId) {
        lockSnapshotFence();
        EmployeeAvailability window = availabilityRepository.findByIdAndEmployeeId(windowId, employeeId)
                .orElseThrow(() -> ApiException.notFound("Availability window not found for this employee."));
        WorkforceDtos.AvailabilityWindowResponse before = WorkforceDtos.AvailabilityWindowResponse.from(window);
        availabilityRepository.delete(window);
        auditService.record(actorUserId, "AVAILABILITY_DELETED", "EMPLOYEE_AVAILABILITY", windowId, before, null);
    }

    private void lockSnapshotFence() {
        settingsRepository.findSingletonForUpdate()
                .orElseThrow(() -> ApiException.notFound("Restaurant settings have not been initialized."));
    }

    private void validateAvailabilityWindow(WorkforceDtos.CreateAvailabilityRequest request) {
        if (!request.endTime().isAfter(request.startTime())) {
            throw ApiException.businessRule(
                    "INVALID_TIME_WINDOW",
                    "Availability endTime must be strictly after startTime. Split overnight availability across two days."
            );
        }
        boolean isRecurring = request.windowType() == AvailabilityType.RECURRING_AVAILABLE
                || request.windowType() == AvailabilityType.RECURRING_UNAVAILABLE;
        if (isRecurring) {
            if (request.dayOfWeek() == null || request.specificDate() != null) {
                throw ApiException.businessRule(
                        "INVALID_AVAILABILITY_WINDOW",
                        "Recurring availability requires dayOfWeek (1-7) and must omit specificDate."
                );
            }
        } else {
            if (request.specificDate() == null || request.dayOfWeek() != null) {
                throw ApiException.businessRule(
                        "INVALID_AVAILABILITY_WINDOW",
                        "Date-specific availability requires specificDate and must omit dayOfWeek."
                );
            }
        }
    }

    private List<WorkforceDtos.EmployeeSkillResponse> buildSkillResponses(UUID employeeId) {
        Map<UUID, Skill> skills = skillRepository.findAll().stream()
                .collect(Collectors.toMap(Skill::getId, Function.identity()));
        return employeeSkillRepository.findByIdEmployeeId(employeeId).stream()
                .map(es -> toSkillResponse(es, skills.get(es.getSkillId())))
                .filter(r -> r != null)
                .toList();
    }

    private List<WorkforceDtos.EmployeeResponse> toResponsesBatched(List<Employee> employees) {
        if (employees.isEmpty()) {
            return List.of();
        }
        List<UUID> employeeIds = employees.stream().map(Employee::getId).toList();
        Map<UUID, Skill> skillsById = skillRepository.findAll().stream()
                .collect(Collectors.toMap(Skill::getId, Function.identity()));
        Map<UUID, List<WorkforceDtos.EmployeeSkillResponse>> skillsByEmployee = new HashMap<>();
        for (EmployeeSkill es : employeeSkillRepository.findByIdEmployeeIdIn(employeeIds)) {
            Skill skill = skillsById.get(es.getSkillId());
            if (skill != null) {
                skillsByEmployee
                        .computeIfAbsent(es.getEmployeeId(), ignored -> new ArrayList<>())
                        .add(toSkillResponse(es, skill));
            }
        }
        return employees.stream()
                .map(e -> WorkforceDtos.EmployeeResponse.from(
                        e, skillsByEmployee.getOrDefault(e.getId(), List.of())))
                .toList();
    }

    private static WorkforceDtos.EmployeeSkillResponse toSkillResponse(EmployeeSkill es, Skill skill) {
        if (skill == null) {
            return null;
        }
        return new WorkforceDtos.EmployeeSkillResponse(
                skill.getId(),
                skill.getCode(),
                skill.getName(),
                skill.isCertification(),
                es.getProficiencyLevel(),
                es.isCertified(),
                es.getExpiresAt()
        );
    }
}
