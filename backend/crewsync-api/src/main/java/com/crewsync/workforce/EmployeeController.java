package com.crewsync.workforce;

import com.crewsync.shared.SecurityUtils;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/employees")
public class EmployeeController {

    private final EmployeeService employeeService;

    public EmployeeController(EmployeeService employeeService) {
        this.employeeService = employeeService;
    }

    @GetMapping
    public ResponseEntity<List<WorkforceDtos.EmployeeResponse>> list(
            @RequestParam(required = false) Department department,
            @RequestParam(required = false) Boolean active,
            @AuthenticationPrincipal Jwt jwt) {
        if (SecurityUtils.isManager(jwt)) {
            return ResponseEntity.ok(employeeService.listForManager(department, active));
        }
        return ResponseEntity.ok(
                SecurityUtils.employeeId(jwt)
                        .map(employeeService::listSelf)
                        .orElseGet(List::of)
        );
    }

    @PostMapping
    @PreAuthorize("hasRole('MANAGER')")
    public ResponseEntity<WorkforceDtos.EmployeeResponse> create(
            @Valid @RequestBody WorkforceDtos.CreateEmployeeRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(employeeService.create(request, SecurityUtils.userId(jwt)));
    }

    @GetMapping("/{id}")
    public ResponseEntity<WorkforceDtos.EmployeeResponse> getById(
            @PathVariable UUID id,
            @AuthenticationPrincipal Jwt jwt) {
        SecurityUtils.requireManagerOrSelf(jwt, id);
        return ResponseEntity.ok(employeeService.getById(id));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('MANAGER')")
    public ResponseEntity<WorkforceDtos.EmployeeResponse> update(
            @PathVariable UUID id,
            @Valid @RequestBody WorkforceDtos.UpdateEmployeeRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok(employeeService.update(id, request, SecurityUtils.userId(jwt)));
    }

    @PutMapping("/{id}/skills")
    @PreAuthorize("hasRole('MANAGER')")
    public ResponseEntity<List<WorkforceDtos.EmployeeSkillResponse>> upsertSkills(
            @PathVariable UUID id,
            @Valid @RequestBody WorkforceDtos.UpsertEmployeeSkillsRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok(employeeService.upsertSkills(id, request, SecurityUtils.userId(jwt)));
    }

    @GetMapping("/{id}/availability")
    public ResponseEntity<List<WorkforceDtos.AvailabilityWindowResponse>> listAvailability(
            @PathVariable UUID id,
            @AuthenticationPrincipal Jwt jwt) {
        SecurityUtils.requireManagerOrSelf(jwt, id);
        return ResponseEntity.ok(employeeService.listAvailability(id));
    }

    @PostMapping("/{id}/availability")
    public ResponseEntity<WorkforceDtos.AvailabilityWindowResponse> addAvailability(
            @PathVariable UUID id,
            @Valid @RequestBody WorkforceDtos.CreateAvailabilityRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        SecurityUtils.requireManagerOrSelf(jwt, id);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(employeeService.addAvailability(id, request, SecurityUtils.userId(jwt)));
    }

    @DeleteMapping("/{id}/availability/{windowId}")
    public ResponseEntity<Void> deleteAvailability(
            @PathVariable UUID id,
            @PathVariable UUID windowId,
            @AuthenticationPrincipal Jwt jwt) {
        SecurityUtils.requireManagerOrSelf(jwt, id);
        employeeService.deleteAvailability(id, windowId, SecurityUtils.userId(jwt));
        return ResponseEntity.noContent().build();
    }
}
