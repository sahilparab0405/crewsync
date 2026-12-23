package com.crewsync;

import com.crewsync.auth.RefreshToken;
import com.crewsync.recovery.RecoveryPlan;
import com.crewsync.recovery.RecoveryRun;
import jakarta.persistence.Column;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class FlywaySchemaContractTest {

    private static final List<String> REQUIRED_TABLES = List.of(
            "restaurant_settings",
            "skills",
            "employees",
            "users",
            "refresh_tokens",
            "employee_skills",
            "employee_availability",
            "responsibilities",
            "shifts",
            "shift_responsibilities",
            "absences",
            "recovery_runs",
            "recovery_plans",
            "recovery_plan_changes",
            "consent_requests",
            "workload_ledger",
            "audit_logs"
    );

    @Test
    void v1MigrationContainsAll17ApprovedTablesAndCriticalConstraints() throws IOException {
        String sql;
        try (InputStream is = getClass().getClassLoader().getResourceAsStream("db/migration/V1__init_schema.sql")) {
            assertThat(is).as("V1__init_schema.sql must exist on classpath").isNotNull();
            sql = new String(is.readAllBytes(), StandardCharsets.UTF_8);
        }

        for (String table : REQUIRED_TABLES) {
            assertThat(sql).contains("CREATE TABLE " + table + " (");
        }
        assertThat(sql)
                .contains("CREATE EXTENSION IF NOT EXISTS btree_gist;")
                .contains("chk_ot_le_max_weekly CHECK (overtime_threshold_weekly_minutes <= max_weekly_minutes)")
                .contains("'RECURRING_AVAILABLE'")
                .contains("'DATE_UNAVAILABLE'")
                .contains("excl_shift_no_overlap EXCLUDE USING gist")
                .contains("uq_absences_active_shift")
                .contains("uq_consent_plan_employee UNIQUE (plan_id, employee_id)")
                .contains("CHECK (status IN ('FEASIBLE_PLANS_FOUND', 'INFEASIBLE'))")
                .doesNotContain("DEGRADED_COVERAGE")
                .doesNotContain("MARK_DEFERRED")
                .doesNotContain("organization_id");
    }

    @Test
    void char64ColumnsExplicitlyDeclareFixedCharJdbcType() throws NoSuchFieldException {
        assertChar64Mapping(RefreshToken.class, "tokenHash", "token_hash");
        assertChar64Mapping(RecoveryRun.class, "baseScheduleSnapshotHash", "base_schedule_snapshot_hash");
        assertChar64Mapping(RecoveryPlan.class, "baseScheduleSnapshotHash", "base_schedule_snapshot_hash");
    }

    private static void assertChar64Mapping(Class<?> entity, String fieldName, String columnName)
            throws NoSuchFieldException {
        Field field = entity.getDeclaredField(fieldName);
        JdbcTypeCode jdbcTypeCode = field.getAnnotation(JdbcTypeCode.class);
        Column column = field.getAnnotation(Column.class);

        assertThat(jdbcTypeCode)
                .as("%s.%s must declare @JdbcTypeCode(SqlTypes.CHAR)", entity.getSimpleName(), fieldName)
                .isNotNull();
        assertThat(jdbcTypeCode.value()).isEqualTo(SqlTypes.CHAR);
        assertThat(column).isNotNull();
        assertThat(column.name()).isEqualTo(columnName);
        assertThat(column.length()).isEqualTo(64);
        assertThat(column.columnDefinition()).isEqualToIgnoringCase("char(64)");
    }
}
