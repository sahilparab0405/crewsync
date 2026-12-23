package com.crewsync.recovery;

import com.crewsync.engine.model.EmployeeState;
import com.crewsync.engine.model.PlanningSnapshot;
import com.crewsync.engine.model.PolicyConfig;
import com.crewsync.engine.model.ShiftDutyState;
import com.crewsync.engine.model.ShiftState;
import com.crewsync.engine.model.SkillGrant;
import com.crewsync.scheduling.Shift;
import com.crewsync.scheduling.ShiftResponsibility;
import com.crewsync.seed.WorkloadLedger;
import com.crewsync.workforce.EmployeeAvailability;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Produces a deterministic, canonical SHA-256 fingerprint covering every
 * business-relevant input that affects feasibility (H1–H6) or scoring (S1–S3).
 * Excludes volatile fields such as createdAt, updatedAt, notes, and clock time.
 */
public final class SnapshotHasher {

    private SnapshotHasher() {}

    public static String sha256(PlanningSnapshot snapshot,
                                Map<UUID, Integer> employeeVersions,
                                Map<UUID, Integer> shiftVersions,
                                List<EmployeeAvailability> availabilityWindows,
                                List<Shift> shiftEntities,
                                List<ShiftResponsibility> shiftDutyEntities,
                                List<WorkloadLedger> workloadLedgerEntries) {
        StringBuilder sb = new StringBuilder(2048);

        PolicyConfig p = snapshot.policy();
        sb.append("POLICY|")
                .append(p.timezone().getId()).append('|')
                .append(p.minRestMinutes()).append('|')
                .append(p.maxDailyMinutes()).append('|')
                .append(p.maxWeeklyMinutes()).append('|')
                .append(p.overtimeThresholdWeeklyMinutes()).append('|')
                .append(p.fairnessLookbackDays()).append('|')
                .append(p.maxChainDepth()).append('\n');

        sb.append("GAP|")
                .append(snapshot.absentShiftId()).append('|')
                .append(snapshot.absentEmployeeId()).append('\n');

        List<EmployeeState> sortedEmployees = new ArrayList<>(snapshot.employees());
        sortedEmployees.sort(Comparator.comparing(EmployeeState::id));
        for (EmployeeState e : sortedEmployees) {
            int ver = employeeVersions.getOrDefault(e.id(), 0);
            sb.append("EMP|")
                    .append(e.id()).append('|')
                    .append(ver).append('|')
                    .append(e.active()).append('|')
                    .append(e.department().name()).append('|')
                    .append(e.targetWeeklyMinutes()).append('|')
                    .append(e.maxWeeklyMinutesOverride() == null ? "" : e.maxWeeklyMinutesOverride()).append('|')
                    .append(e.extraMinutesLookback()).append('\n');

            List<Map.Entry<UUID, SkillGrant>> sortedSkills = new ArrayList<>(e.skills().entrySet());
            sortedSkills.sort(Map.Entry.comparingByKey());
            for (Map.Entry<UUID, SkillGrant> entry : sortedSkills) {
                SkillGrant g = entry.getValue();
                sb.append("SKILL|")
                        .append(e.id()).append('|')
                        .append(entry.getKey()).append('|')
                        .append(g.proficiencyLevel()).append('|')
                        .append(g.certified()).append('|')
                        .append(g.expiresAt() == null ? "" : g.expiresAt()).append('\n');
            }
        }

        List<EmployeeAvailability> sortedAvail = new ArrayList<>(availabilityWindows);
        sortedAvail.sort(Comparator.comparing(EmployeeAvailability::getId));
        for (EmployeeAvailability a : sortedAvail) {
            sb.append("AVAIL|")
                    .append(a.getId()).append('|')
                    .append(a.getEmployeeId()).append('|')
                    .append(a.getWindowType().name()).append('|')
                    .append(a.getDayOfWeek() == null ? "" : a.getDayOfWeek()).append('|')
                    .append(a.getSpecificDate() == null ? "" : a.getSpecificDate()).append('|')
                    .append(a.getStartTime()).append('|')
                    .append(a.getEndTime()).append('\n');
        }

        Map<UUID, Shift> entityById = shiftEntities.stream()
                .collect(java.util.stream.Collectors.toMap(Shift::getId, s -> s));
        Map<UUID, ShiftResponsibility> dutyEntityById = shiftDutyEntities.stream()
                .collect(java.util.stream.Collectors.toMap(ShiftResponsibility::getId, d -> d));

        List<ShiftState> sortedShifts = new ArrayList<>(snapshot.shifts());
        sortedShifts.sort(Comparator.comparing(ShiftState::id));
        for (ShiftState s : sortedShifts) {
            Shift entity = entityById.get(s.id());
            int ver = shiftVersions.getOrDefault(s.id(), entity == null ? 0 : entity.getVersion());
            String status = entity == null ? "" : entity.getStatus().name();
            sb.append("SHIFT|")
                    .append(s.id()).append('|')
                    .append(ver).append('|')
                    .append(s.department().name()).append('|')
                    .append(s.shiftDate()).append('|')
                    .append(s.startAt().toEpochMilli()).append('|')
                    .append(s.endAt().toEpochMilli()).append('|')
                    .append(s.assignedEmployeeId() == null ? "" : s.assignedEmployeeId()).append('|')
                    .append(status).append('|')
                    .append(s.isPeak()).append('\n');

            List<ShiftDutyState> sortedDuties = new ArrayList<>(s.duties());
            sortedDuties.sort(Comparator.comparing(ShiftDutyState::shiftResponsibilityId));
            for (ShiftDutyState d : sortedDuties) {
                ShiftResponsibility de = dutyEntityById.get(d.shiftResponsibilityId());
                String cov = de == null ? "" : de.getCoverageStatus().name();
                sb.append("DUTY|")
                        .append(s.id()).append('|')
                        .append(d.shiftResponsibilityId()).append('|')
                        .append(d.responsibilityId()).append('|')
                        .append(d.assignedEmployeeId() == null ? "" : d.assignedEmployeeId()).append('|')
                        .append(cov).append('|')
                        .append(d.criticality().name()).append('|')
                        .append(d.requiredSkillId() == null ? "" : d.requiredSkillId()).append('|')
                        .append(d.minProficiency()).append('|')
                        .append(d.requiresCertification()).append('|')
                        .append(d.canShareOnDuty()).append('\n');
            }
        }

        List<WorkloadLedger> sortedLedger = new ArrayList<>(
                workloadLedgerEntries == null ? List.of() : workloadLedgerEntries
        );
        sortedLedger.sort(Comparator.comparing(WorkloadLedger::getId));
        for (WorkloadLedger l : sortedLedger) {
            sb.append("LEDGER|")
                    .append(l.getId()).append('|')
                    .append(l.getEmployeeId()).append('|')
                    .append(l.getEventDate()).append('|')
                    .append(l.getShiftId() == null ? "" : l.getShiftId()).append('|')
                    .append(l.getSourceType()).append('|')
                    .append(l.getMinutesDelta()).append('|')
                    .append(l.getPlanId() == null ? "" : l.getPlanId()).append('\n');
        }

        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(sb.toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm not available", ex);
        }
    }
}
