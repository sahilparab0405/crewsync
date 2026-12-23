package com.crewsync.scheduling;

import com.crewsync.shared.ApiException;
import com.crewsync.shared.SecurityUtils;
import com.crewsync.workforce.Department;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/shifts")
public class ShiftController {

    private final SchedulingService schedulingService;

    public ShiftController(SchedulingService schedulingService) {
        this.schedulingService = schedulingService;
    }

    @GetMapping
    public ResponseEntity<List<SchedulingDtos.ShiftResponse>> list(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(required = false) Department department,
            @RequestParam(required = false, defaultValue = "false") boolean mine,
            @AuthenticationPrincipal Jwt jwt) {

        UUID employeeFilter = null;
        if (!SecurityUtils.isManager(jwt)) {
            // Force mine=true for EMPLOYEE callers regardless of query parameter
            employeeFilter = SecurityUtils.employeeId(jwt)
                    .orElseThrow(() -> ApiException.forbidden(
                            "FORBIDDEN", "Your account is not linked to an employee profile."));
        } else if (mine) {
            employeeFilter = SecurityUtils.employeeId(jwt).orElse(null);
            if (employeeFilter == null) {
                return ResponseEntity.ok(List.of());
            }
        }
        return ResponseEntity.ok(schedulingService.list(from, to, department, employeeFilter));
    }

    @GetMapping("/{id}")
    public ResponseEntity<SchedulingDtos.ShiftResponse> getById(
            @PathVariable UUID id,
            @AuthenticationPrincipal Jwt jwt) {
        SchedulingDtos.ShiftResponse shift = schedulingService.getById(id);
        if (!SecurityUtils.isManager(jwt)) {
            UUID selfId = SecurityUtils.employeeId(jwt)
                    .orElseThrow(() -> ApiException.forbidden(
                            "FORBIDDEN", "Your account is not linked to an employee profile."));
            if (!selfId.equals(shift.assignedEmployeeId())) {
                throw ApiException.forbidden("FORBIDDEN", "You may only view your own assigned shifts.");
            }
        }
        return ResponseEntity.ok(shift);
    }

    @PostMapping
    @PreAuthorize("hasRole('MANAGER')")
    public ResponseEntity<SchedulingDtos.ShiftResponse> create(
            @Valid @RequestBody SchedulingDtos.CreateShiftRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(schedulingService.create(request, SecurityUtils.userId(jwt)));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('MANAGER')")
    public ResponseEntity<SchedulingDtos.ShiftResponse> update(
            @PathVariable UUID id,
            @Valid @RequestBody SchedulingDtos.UpdateShiftRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok(schedulingService.update(id, request, SecurityUtils.userId(jwt)));
    }

    @PatchMapping("/{id}/cancel")
    @PreAuthorize("hasRole('MANAGER')")
    public ResponseEntity<SchedulingDtos.ShiftResponse> cancel(
            @PathVariable UUID id,
            @AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok(schedulingService.cancel(id, SecurityUtils.userId(jwt)));
    }
}
