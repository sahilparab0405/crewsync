package com.crewsync.settings;

import com.crewsync.shared.ApiException;
import com.crewsync.shared.AuditService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SettingsServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-22T06:30:00Z");

    @Mock private RestaurantSettingsRepository repository;
    @Mock private AuditService auditService;

    @Test
    void updatePersistsValidRulesAndWritesAuditEntry() {
        SettingsService service = new SettingsService(repository, auditService, Clock.fixed(NOW, ZoneOffset.UTC));
        RestaurantSettings existing = new RestaurantSettings(
                (short) 1, "Harbour Hearth Bistro", "Asia/Kolkata",
                600, 540, 2880, 2400, 14, (short) 2, 120, NOW.minusSeconds(60)
        );
        when(repository.findSingletonForUpdate()).thenReturn(Optional.of(existing));

        UUID actorId = UUID.randomUUID();
        SettingsDtos.UpdateSettingsRequest req = new SettingsDtos.UpdateSettingsRequest(
                "Harbour Hearth Bistro", "Asia/Kolkata", 600, 540, 2880, 2400, 21, (short) 2, 90
        );
        SettingsDtos.SettingsResponse updated = service.update(req, actorId);

        assertThat(updated.fairnessLookbackDays()).isEqualTo(21);
        assertThat(updated.consentTimeoutMinutes()).isEqualTo(90);
        verify(repository).findSingletonForUpdate();
        verify(auditService).record(eq(actorId), eq("SETTINGS_UPDATED"), eq("RESTAURANT_SETTINGS"), any(), any(), any());
    }

    @Test
    void updateRejectsOvertimeThresholdAboveWeeklyHardCap() {
        SettingsService service = new SettingsService(repository, auditService, Clock.fixed(NOW, ZoneOffset.UTC));
        SettingsDtos.UpdateSettingsRequest bad = new SettingsDtos.UpdateSettingsRequest(
                "Harbour Hearth Bistro", "Asia/Kolkata", 600, 540, 2880, 3000, 14, (short) 2, 120
        );

        assertThatThrownBy(() -> service.update(bad, UUID.randomUUID()))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("Overtime threshold cannot exceed");
    }

    @Test
    void updateRejectsInvalidTimezone() {
        SettingsService service = new SettingsService(repository, auditService, Clock.fixed(NOW, ZoneOffset.UTC));
        SettingsDtos.UpdateSettingsRequest bad = new SettingsDtos.UpdateSettingsRequest(
                "Harbour Hearth Bistro", "Mars/Olympus", 600, 540, 2880, 2400, 14, (short) 2, 120
        );

        assertThatThrownBy(() -> service.update(bad, UUID.randomUUID()))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("Unknown IANA timezone");
    }
}
