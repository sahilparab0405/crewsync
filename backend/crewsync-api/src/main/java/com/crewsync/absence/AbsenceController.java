package com.crewsync.absence;

import com.crewsync.shared.SecurityUtils;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/absences")
@PreAuthorize("hasRole('MANAGER')")
public class AbsenceController {

    private final AbsenceService absenceService;

    public AbsenceController(AbsenceService absenceService) {
        this.absenceService = absenceService;
    }

    @GetMapping
    public ResponseEntity<List<AbsenceDtos.AbsenceResponse>> list(
            @RequestParam(required = false) AbsenceStatus status) {
        return ResponseEntity.ok(absenceService.list(status));
    }

    @GetMapping("/{id}")
    public ResponseEntity<AbsenceDtos.AbsenceResponse> getById(@PathVariable UUID id) {
        return ResponseEntity.ok(absenceService.getById(id));
    }

    @PostMapping
    public ResponseEntity<AbsenceDtos.AbsenceResponse> report(
            @Valid @RequestBody AbsenceDtos.ReportAbsenceRequest request,
            @AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(absenceService.reportPreShiftAbsence(request, SecurityUtils.userId(jwt)));
    }
}
